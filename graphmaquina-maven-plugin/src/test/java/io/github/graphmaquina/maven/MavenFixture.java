package io.github.graphmaquina.maven;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.graphmaquina.maven.Coordinates.ArtifactId;
import io.github.graphmaquina.maven.Coordinates.GroupId;
import io.github.graphmaquina.name.ActionName;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;

/**
 * Test-only helper that materializes a minimal Maven project against the published StateGraph artifacts and
 * builds it with a real {@code mvn} process. This is test-support code, not a production API.
 *
 * <p>Nothing here instantiates a Mojo: every assertion is made about what the packaged plugin did when Maven
 * looked it up in a file repository, resolved its descriptor and ran one of its goals. The build uses neither the
 * developer's settings file nor the developer's local repository: it runs with an explicit settings file naming
 * the fixture repository and with {@code -Dmaven.repo.local} pointing at one local repository shared by every test
 * of this module.</p>
 *
 * <p>Every project lives under a directory whose name carries a space and a non-ASCII character, either
 * {@code fixture project ñ} or {@code consumer project ñ}, so every build also exercises the request encoding and
 * the process invocation over a path that is not plain ASCII.</p>
 */
@RequiredArgsConstructor(access = AccessLevel.PRIVATE)
public final class MavenFixture {

    /** The published index a compilation leaves beside its classes, as an entry of the jar. */
    static final ResourceName EXPORTS = new ResourceName("META-INF/graphmaquina/exports.json");

    /** The annotation that carrier holds, which is what makes a generated source the carrier. */
    private static final String CARRIER_MARKER = "@GraphCompilation(";

    /** The published index of the main compilation, beside its classes, relative to the project directory. */
    static final Path MAIN_EXPORTS = Path.of("target/classes/META-INF/graphmaquina/exports.json");

    /** The published index of the test compilation, beside its own classes, relative to the project directory. */
    static final Path TEST_EXPORTS = Path.of("target/test-classes/META-INF/graphmaquina/exports.json");

    /** Where the generator writes the sources of the main compilation, relative to the project directory. */
    static final Path GENERATED_SOURCES = Path.of("target/generated-sources/graphmaquina");

    /** The POM of a project, relative to its directory. */
    static final Path POM = Path.of("pom.xml");

    /** The group of every artifact of GraphMaquina. */
    static final GroupId GRAPHMAQUINA = new GroupId("io.github.graphmaquina");
    static final ArtifactId CORE = new ArtifactId("graphmaquina-core");

    /** What the name of the transcript of a child process of a fixture starts with. */
    static final String TRANSCRIPT_PREFIX = "publications-";

    /** An encoding other than the UTF-8 that the POM of a fixture names. */
    static final EncodingName LATIN_1 = new EncodingName("ISO-8859-1");

    /** The programs of {@link #recoverySources} and of {@link #submachineSources}. */
    static final ClassName PUBLICATIONS = new ClassName("fxr.Publications");
    static final ClassName BOOKKEEPING_PROGRAM = new ClassName("fxs.Bookkeeping");

    /** What the name of a Java source ends with. */
    static final String SOURCE_SUFFIX = ".java";
    /** What the name of a jar ends with. */
    static final String JAR_SUFFIX = ".jar";

    /**
     * The program {@code fxs.Bookkeeping}: it books a stay, captures its deposit and its balance, captures the
     * deposit of a booking that was never booked, and prints what each call did.
     */
    private static final String BOOKKEEPING = """
            package fxs;

            import io.github.graphmaquina.api.Outcome;
            import io.github.graphmaquina.api.SubmachineStart;
            import io.github.graphmaquina.api.TransitionRecord;

            /** Runs a stay through both of its payments, then a payment whose booking was never booked. */
            public final class Bookkeeping {

                private Bookkeeping() {
                }

                public static void main(String[] arguments) {
                    Ledger ledger = new Ledger();
                    Payment deposit = new Payment("deposit");
                    Payment balance = new Payment("balance");
                    Booking stay = new Booking("stay", deposit, balance);
                    Payment early = new Payment("early");
                    Booking unbooked = new Booking("unbooked", early, new Payment("late"));
                    ledger.register(stay);
                    ledger.register(unbooked);
                    try (Billing billing = BillingRuntime.builder(ledger).build()) {
                        print("book", billing.bookings().book(stay));
                        print("deposit", billing.payments().capture(deposit));
                        print("balance", billing.payments().capture(balance));
                        print("early", billing.payments().capture(early));
                    }
                    System.out.println("BILLING states stay=" + stay.status() + " deposit=" + deposit.status()
                            + " balance=" + balance.status() + " unbooked=" + unbooked.status()
                            + " early=" + early.status());
                }

                /** Prints the status of {@code outcome}, then its refusal, its hops and its starts. */
                private static void print(String call, Outcome<?, ?, ?> outcome) {
                    StringBuilder line = new StringBuilder("BILLING ").append(call).append(' ')
                            .append(outcome.status());
                    if (outcome instanceof Outcome.Rejected<?, ?, ?> rejected) {
                        line.append(' ').append(rejected.kind()).append(' ').append(rejected.reason().text());
                    }
                    for (TransitionRecord<?, ?, ?> hop : outcome.records()) {
                        line.append(' ').append(hop.from()).append('-').append(hop.transition())
                                .append("->").append(hop.to());
                    }
                    for (SubmachineStart<?, ?, ?> start : outcome.starts()) {
                        line.append(" start ").append(start.node()).append(':').append(start.child())
                                .append(':').append(start.initial());
                    }
                    System.out.println(line);
                }
            }
            """;

    private final Path directory;
    private final Path settings;
    private final FixtureProject project;

    /**
     * Writes the consumer project of {@code src/test/resources/it/basic/pom.xml} with the shared adapter domain
     * — {@code fx.Status}, {@code fx.Transition}, {@code fx.Order}, {@code fx.Actions}, {@code fx.OrderRefusal},
     * {@code fx.Orders} and the unmarked {@code fx.Unrelated} — and the settings file that resolves StateGraph from
     * {@code repository}.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static MavenFixture basic(Path directory, Path repository) throws IOException {
        return project(directory, repository, domainSources());
    }

    /**
     * The project {@link #basic} writes, with {@code sources} in place of the shared adapter domain.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @param sources the compilation units of the main source root, keyed by qualified name
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static MavenFixture project(Path directory, Path repository, Map<ClassName, String> sources)
            throws IOException {
        MavenFixture fixture = write(directory, FixtureProject.BASIC, repository);
        fixture.writeSources(sources);
        return fixture;
    }

    /**
     * Writes a second project that depends on the installed jar of {@link #basic}, or of {@link #project}, and on
     * nothing else of it: no source of the producer is on its source path, so everything its generation resolves
     * comes from the index the producer published inside that jar.
     *
     * @param directory the temporary directory to materialize the project under
     * @param repository the file Maven repository the StateGraph artifacts were published to
     * @return a fixture bound to the written project
     * @throws IOException if the project cannot be written
     * @throws IllegalStateException if {@code repository} is not an existing directory
     */
    public static MavenFixture consumer(Path directory, Path repository) throws IOException {
        return write(directory, FixtureProject.CONSUMER, repository);
    }

    /**
     * Turns this project into the {@code pom} parent of one {@code jar} module, {@code app}, which declares nothing
     * but its parent: the compiler configuration and the six StateGraph executions reach it by inheritance, the
     * way a multi-module build configures them once. The shared domain moves into the module, so the parent
     * itself has nothing to compile.
     *
     * @return a fixture bound to the module; {@link #run} on the fixture this method was called on builds the
     *     parent and the module
     * @throws IOException if the projects cannot be rewritten
     */
    public MavenFixture module() throws IOException {
        becomeParentOf(List.of(FixtureProject.MODULE));
        return writeModule(FixtureProject.MODULE, domainSources());
    }

    /**
     * Turns this project into the {@code pom} parent of the two modules of the cross-module scenarios, the way
     * {@link #module} does: {@code producer}, which holds the producer's side of {@link #crossModuleSources}, and
     * {@code consumer}, which holds the consumer's side and depends on {@code fx.build:producer:1.0.0}. Neither
     * declares more than its parent, its packaging and, for {@code consumer}, that dependency: both inherit the rest.
     * Call it on a fixture of {@link #project} with no sources; the parent itself keeps nothing to compile.
     *
     * @return a fixture bound to the {@code consumer} module; {@link #run} on the fixture this method was called on
     *     builds the parent and both modules in one reactor
     * @throws IOException if the projects cannot be rewritten
     */
    public MavenFixture reactor() throws IOException {
        becomeParentOf(List.of(FixtureProject.REACTOR_PRODUCER, FixtureProject.REACTOR_CONSUMER));
        writeModule(FixtureProject.REACTOR_PRODUCER, crossModuleSources(CrossModuleProject.PRODUCER));
        return writeModule(FixtureProject.REACTOR_CONSUMER, crossModuleSources(CrossModuleProject.CONSUMER));
    }

    /**
     * Turns this project into the {@code pom} parent of three modules, each holding the sources
     * {@link #crossModuleSources} reads for it: {@code refusals}, an enum of reasons and a detail, which takes nothing
     * from this parent and depends on core alone; {@code loans}, the machine that names that enum; and {@code desk},
     * the program that runs it. {@code loans} and {@code desk} inherit from this parent as the modules of
     * {@link #reactor} do. Call it on a fixture of {@link #project} with no sources.
     *
     * @return a fixture bound to the {@code desk} module; {@link #run} on the fixture this method was called on builds
     *     the parent and the three modules in one reactor
     * @throws IOException if the projects cannot be rewritten
     */
    public MavenFixture reasonsReactor() throws IOException {
        becomeParentOf(List.of(FixtureProject.REFUSALS, FixtureProject.LOANS, FixtureProject.DESK));
        writeModule(FixtureProject.REFUSALS, crossModuleSources(CrossModuleProject.REFUSALS));
        writeModule(FixtureProject.LOANS, crossModuleSources(CrossModuleProject.LOANS));
        return writeModule(FixtureProject.DESK, crossModuleSources(CrossModuleProject.DESK));
    }

    /** The jar the {@code package} phase of {@code module}, a module of this parent, writes. */
    Path jarOf(FixtureProject module) {
        return directory.resolve(module.directory()).resolve(module.jar());
    }

    /** The classpath the request of the main generation of {@code module}, a module of this parent, lists. */
    List<Path> generationClasspathOf(FixtureProject module) {
        JsonObject request = readJson(directory.resolve(module.directory())
                .resolve(GenerationFile.REQUEST.in(SourceSet.MAIN)));
        return request.getAsJsonArray(RequestMember.CLASSPATH.toString()).asList().stream()
                .map((JsonElement entry) -> Path.of(entry.getAsString()))
                .toList();
    }

    /** Makes this project's POM the {@code pom} parent of {@code modules} and removes its own sources. */
    private void becomeParentOf(List<FixtureProject> modules) throws IOException {
        StringBuilder declared = new StringBuilder("<packaging>pom</packaging>\n\n  <modules>");
        for (FixtureProject module : modules) {
            declared.append("\n    <module>").append(module.directory()).append("</module>");
        }
        editPom(new PomPlace("<packaging>jar</packaging>"), declared.append("\n  </modules>").toString());
        deleteRecursively(directory.resolve(SourceSet.SOURCES));
    }

    /** Writes {@code module} as a module of this parent, with {@code sources} as its sources. */
    private MavenFixture writeModule(FixtureProject module, Map<ClassName, String> sources) throws IOException {
        Path written = Files.createDirectories(directory.resolve(module.directory()));
        Files.writeString(written.resolve(POM), template(module), StandardCharsets.UTF_8);
        MavenFixture fixture = new MavenFixture(written, settings, module);
        fixture.writeSources(sources);
        return fixture;
    }

    /** Materializes one project: its POM from the test resources and the settings file of every build. */
    private static MavenFixture write(Path directory, FixtureProject project, Path repository) throws IOException {
        if (!Files.isDirectory(repository)) {
            throw new IllegalStateException("the fixture repository " + repository + " does not exist; run"
                    + " ./gradlew :graphmaquina-maven-plugin:publishMavenPublicationToAdapterTestsRepository"
                    + " :graphmaquina-core:publishMavenPublicationToAdapterTestsRepository"
                    + " :graphmaquina-codegen:publishMavenPublicationToAdapterTestsRepository"
                    + " :graphmaquina-processor:publishMavenPublicationToAdapterTestsRepository first");
        }
        Path written = Files.createDirectories(directory.resolve(project.directory()));
        Files.writeString(written.resolve(POM), template(project), StandardCharsets.UTF_8);
        Path settings = written.resolve("settings.xml");
        Files.writeString(settings, settings(repository), StandardCharsets.UTF_8);
        return new MavenFixture(written, settings, project);
    }

    /**
     * The POM of {@code project}, read from the test resources rather than duplicated here.
     * {@code @GRAPHMAQUINA_VERSION@} is the only token replaced, with the version this build resolved.
     */
    private static String template(FixtureProject project) throws IOException {
        try (InputStream stream = MavenFixture.class.getResourceAsStream(project.pom())) {
            if (stream == null) {
                throw new IllegalStateException("the fixture POM " + project.pom() + " is not on the test classpath");
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8)
                    .replace("@GRAPHMAQUINA_VERSION@", graphmaquinaVersion());
        }
    }

    /**
     * The settings file of every fixture build: one active profile whose dependency and plugin repositories are
     * the file repository this build published to, with snapshots enabled and always re-read, followed by Maven
     * Central for everything else the consumer project needs.
     */
    private static String settings(Path repository) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <settings xmlns="http://maven.apache.org/SETTINGS/1.0.0"
                          xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                          xsi:schemaLocation="http://maven.apache.org/SETTINGS/1.0.0 \
                https://maven.apache.org/xsd/settings-1.0.0.xsd">
                  <profiles>
                    <profile>
                      <id>graphmaquina-fixture</id>
                      <repositories>
                        <repository>
                          <id>graphmaquina-adapter-tests</id>
                          <url>%1$s</url>
                          <releases><enabled>true</enabled></releases>
                          <snapshots><enabled>true</enabled><updatePolicy>always</updatePolicy></snapshots>
                        </repository>
                        <repository>
                          <id>central</id>
                          <url>https://repo.maven.apache.org/maven2</url>
                          <releases><enabled>true</enabled></releases>
                          <snapshots><enabled>false</enabled></snapshots>
                        </repository>
                      </repositories>
                      <pluginRepositories>
                        <pluginRepository>
                          <id>graphmaquina-adapter-tests</id>
                          <url>%1$s</url>
                          <releases><enabled>true</enabled></releases>
                          <snapshots><enabled>true</enabled><updatePolicy>always</updatePolicy></snapshots>
                        </pluginRepository>
                        <pluginRepository>
                          <id>central</id>
                          <url>https://repo.maven.apache.org/maven2</url>
                          <releases><enabled>true</enabled></releases>
                          <snapshots><enabled>false</enabled></snapshots>
                        </pluginRepository>
                      </pluginRepositories>
                    </profile>
                  </profiles>
                  <activeProfiles>
                    <activeProfile>graphmaquina-fixture</activeProfile>
                  </activeProfiles>
                </settings>
                """.formatted(repository.toUri().toString());
    }

    /**
     * The shared adapter domain, one entry per compilation unit, keyed by qualified name, so a test can vary one
     * declaration and rewrite the whole source tree with it.
     *
     * @return a mutable copy of the domain
     */
    public static Map<ClassName, String> domainSources() {
        Map<ClassName, String> sources = new LinkedHashMap<>();
        addStatesAndEntity(sources);
        addActionsAndFacade(sources);
        sources.put(SharedDomain.UNRELATED, """
                package fx;

                /** A type no marker mentions, kept to prove that cleanup is selective. */
                public final class Unrelated {

                    private Unrelated() {
                    }
                }
                """);
        return sources;
    }

    /** The states, the transitions and the entity of the order graph. */
    private static void addStatesAndEntity(Map<ClassName, String> sources) {
        sources.put(new ClassName("fx.Status"), """
                package fx;

                /** The states an order moves through. */
                public enum Status { NEW, DONE }
                """);
        sources.put(new ClassName("fx.Transition"), """
                package fx;

                /** The identified transitions of the order graph. */
                public enum Transition { APPROVE }
                """);
        sources.put(SharedDomain.ORDER, """
                package fx;

                import io.github.graphmaquina.annotation.GraphProperty;
                import lombok.Getter;
                import lombok.Setter;

                /** The entity of the graph; Lombok writes the accessors the processor resolves. */
                @Getter
                @Setter
                public final class Order {

                    @GraphProperty
                    private String id = "order";

                    @GraphProperty
                    private Status status = Status.NEW;
                }
                """);
    }

    /** The action host, the reasons and the machine facade of the order graph. */
    private static void addActionsAndFacade(Map<ClassName, String> sources) {
        sources.put(SharedDomain.ACTIONS, """
                package fx;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the graph. */
                public final class Actions {

                    @GraphAction
                    public ActionOutcome approve(TransitionContext<Order, Status, Transition> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        addReasons(sources, new ClassName("fx.OrderRefusal"), """
                APPROVE_FIRST("a new order is approved")
                """);
        sources.put(SharedDomain.ORDERS, orders(SharedDomain.ORDERS, SharedDomain.APPROVE_ACTION));
    }

    /**
     * Adds {@code type}, an enum of rejection reasons in plain Java whose text is the words of each constant.
     *
     * @param sources the sources the enum joins
     * @param type the name of the enum
     * @param constants its constants in their order, one a line, each with its words
     */
    private static void addReasons(Map<ClassName, String> sources, ClassName type, String constants) {
        int dot = type.value().lastIndexOf('.');
        sources.put(type, """
                package %1$s;

                import io.github.graphmaquina.api.RejectionReason;

                /** Why a machine of this package refuses a request. */
                public enum %2$s implements RejectionReason {
                %3$s;

                    private final String text;

                    %2$s(String text) {
                        this.text = text;
                    }

                    @Override
                    public String text() {
                        return text;
                    }
                }
                """.formatted(type.value().substring(0, dot), type.value().substring(dot + 1),
                constants.indent(4).stripTrailing()));
    }

    /**
     * One facade declaration of the shared domain, so a test can rename the machine or the action it binds.
     *
     * @param facade the qualified name of the machine interface, in the package of the domain
     * @param action the action its one operation binds, which takes its name; the generated symbol has it capitalized
     * @return the source of the facade
     */
    public static String orders(ClassName facade, ActionName action) {
        String machine = facade.value().substring(facade.value().lastIndexOf('.') + 1);
        String operation = action.value();
        String symbol = Character.toUpperCase(operation.charAt(0)) + operation.substring(1);
        return """
                package fx;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fx.Status.DONE;
                import static fx.Status.NEW;
                import static fx.Transition.APPROVE;

                /** The machine of the fixture. */
                @GenerateGraphApi(reasons = OrderRefusal.class)
                @%1$sGraph.Definition(initial = NEW, terminals = DONE,
                    state = OrderRefs.Status.class, id = OrderRefs.Id.class)
                @%1$sGraph.StatePolicy(state = NEW, otherwise = OrderRefusal.APPROVE_FIRST)
                public interface %1$s extends Machine<Order, Status, Transition> {

                    @%1$sGraph.Transition(id = APPROVE, from = NEW, to = DONE, action = ActionsRefs.%2$s.class)
                    Outcome<Order, Status, Transition> %3$s(Order order);
                }
                """.formatted(machine, symbol, operation);
    }

    /**
     * The publication domain of typed recovery, in a package of its own: {@code fxr.Tickets} declares PUBLISH with
     * two {@code recoveries}, a {@code failsOn} type and a fallback, {@code fxr.TicketActions} makes each ticket meet
     * the failure its id names, and {@code fxr.Publications} publishes one ticket per route and prints one line
     * {@code ROUTED <id> <recovery> <state> kind=<kind> cause=<cause>} for each.
     *
     * @return a mutable copy of the domain, one entry per compilation unit, keyed by qualified name
     */
    public static Map<ClassName, String> recoverySources() {
        Map<ClassName, String> sources = new LinkedHashMap<>();
        addPublicationVocabulary(sources);
        addProviderExceptions(sources);
        addTicket(sources);
        addTicketActions(sources);
        addReasons(sources, new ClassName("fxr.TicketRefusal"), """
                PUBLISH_FIRST("publish the ticket"),
                RETRY_EXPLICITLY("retry the publication explicitly"),
                CLOSE_REJECTED("close the rejected ticket"),
                CLOSE_AFTER_REVIEW("close after manual review")
                """);
        addPublicationMachine(sources);
        addPublicationProgram(sources);
        return sources;
    }

    /** The states, the transitions and the failure kinds of the publication graph. */
    private static void addPublicationVocabulary(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxr.TicketState"), """
                package fxr;

                /** The states a ticket moves through. */
                public enum TicketState {
                    READY, PUBLISHED, RETRY_PENDING, REJECTED_BY_PROVIDER, INTEGRATION_FAILED, CLOSED
                }
                """);
        sources.put(new ClassName("fxr.TicketChange"), """
                package fxr;

                /** The identified transitions of the publication graph. */
                public enum TicketChange {
                    PUBLISH, SCHEDULE_RETRY, RECORD_REJECTION, MARK_INTEGRATION_FAILED, RETRY, CLOSE
                }
                """);
        sources.put(new ClassName("fxr.PublicationFailures"), """
                package fxr;

                import io.github.graphmaquina.api.FailureKind;

                /** The failure kinds the publication adapter reports. */
                public final class PublicationFailures {

                    private PublicationFailures() {
                    }

                    /** The provider could not take the publication now. */
                    public record Unavailable() implements FailureKind {
                    }

                    /** The provider refused the content. */
                    public record Rejected() implements FailureKind {
                    }
                }
                """);
    }

    /** The exceptions the provider's adapter throws. */
    private static void addProviderExceptions(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxr.ServiceUnavailableException"), """
                package fxr;

                /** Thrown when the provider is temporarily unavailable. */
                public final class ServiceUnavailableException extends RuntimeException {

                    public ServiceUnavailableException(String message) {
                        super(message);
                    }
                }
                """);
        sources.put(new ClassName("fxr.ProviderRejectedException"), """
                package fxr;

                /** Thrown when the provider rejects the request. */
                public final class ProviderRejectedException extends RuntimeException {

                    public ProviderRejectedException(String message) {
                        super(message);
                    }
                }
                """);
        sources.put(new ClassName("fxr.InvalidResponseException"), """
                package fxr;

                /** Thrown when the provider's response cannot be read. */
                public final class InvalidResponseException extends RuntimeException {

                    public InvalidResponseException(String message) {
                        super(message);
                    }
                }
                """);
    }

    /** The entity of the publication graph, and what its id says: the answer its publication gets. */
    private static void addTicket(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxr.ProviderAnswer"), """
                package fxr;

                /** The answers of the provider that make a publication fail. */
                public enum ProviderAnswer { UNAVAILABLE, REJECTED, INVALID }
                """);
        sources.put(new ClassName("fxr.Ticket"), """
                package fxr;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the publication graph; its id is the answer its publication gets. */
                public final class Ticket {

                    private final ProviderAnswer id;

                    @GraphProperty
                    private TicketState status = TicketState.READY;

                    public Ticket(ProviderAnswer id) {
                        this.id = id;
                    }

                    @GraphProperty
                    public ProviderAnswer getId() {
                        return id;
                    }

                    public TicketState getStatus() {
                        return status;
                    }

                    public void setStatus(TicketState value) {
                        status = value;
                    }
                }
                """);
    }

    /** The action host of the publication graph: the id of each ticket picks the failure it meets. */
    private static void addTicketActions(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxr.TicketActions"), """
                package fxr;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the publication graph: the id of each ticket picks the failure it meets. */
                public final class TicketActions {

                    @GraphAction
                    public ActionOutcome publish(TransitionContext<Ticket, TicketState, TicketChange> context) {
                        return switch (context.entity().getId()) {
                            case UNAVAILABLE -> ActionOutcome.failed(PublicationFailures.Unavailable.class,
                                    "provider unavailable");
                            case REJECTED -> throw new ProviderRejectedException("content rejected");
                            case INVALID -> throw new InvalidResponseException("unreadable response");
                        };
                    }
                }
                """);
    }

    /** The machine whose PUBLISH declares the recoveries. */
    private static void addPublicationMachine(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxr.Tickets"), """
                package fxr;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxr.TicketState.CLOSED;
                import static fxr.TicketState.INTEGRATION_FAILED;
                import static fxr.TicketState.PUBLISHED;
                import static fxr.TicketState.READY;
                import static fxr.TicketState.REJECTED_BY_PROVIDER;
                import static fxr.TicketState.RETRY_PENDING;

                /** The publication machine: a failure of PUBLISH takes the route its kind or its type selects. */
                @GenerateGraphApi(reasons = TicketRefusal.class)
                @TicketsGraph.Definition(initial = READY, terminals = {PUBLISHED, CLOSED}, allowsCycle = READY,
                    state = TicketRefs.Status.class, id = TicketRefs.Id.class)
                @TicketsGraph.StatePolicy(state = READY, otherwise = TicketRefusal.PUBLISH_FIRST)
                @TicketsGraph.StatePolicy(state = RETRY_PENDING, otherwise = TicketRefusal.RETRY_EXPLICITLY)
                @TicketsGraph.StatePolicy(state = REJECTED_BY_PROVIDER, otherwise = TicketRefusal.CLOSE_REJECTED)
                @TicketsGraph.StatePolicy(state = INTEGRATION_FAILED, otherwise = TicketRefusal.CLOSE_AFTER_REVIEW)
                @TicketsGraph.Transition(id = TicketChange.SCHEDULE_RETRY, from = READY, to = RETRY_PENDING)
                @TicketsGraph.Transition(id = TicketChange.RECORD_REJECTION, from = READY, to = REJECTED_BY_PROVIDER)
                @TicketsGraph.Transition(id = TicketChange.MARK_INTEGRATION_FAILED, from = READY,
                    to = INTEGRATION_FAILED)
                @TicketsGraph.Transition(id = TicketChange.RETRY, from = RETRY_PENDING, to = READY)
                @TicketsGraph.Transition(id = TicketChange.CLOSE, from = {REJECTED_BY_PROVIDER, INTEGRATION_FAILED},
                    to = CLOSED)
                public interface Tickets extends Machine<Ticket, TicketState, TicketChange> {

                    @TicketsGraph.Transition(id = TicketChange.PUBLISH, from = READY, to = PUBLISHED,
                        action = TicketActionsRefs.Publish.class,
                        recoveries = {
                            @TicketsGraph.Recovery(kind = PublicationFailures.Unavailable.class,
                                transition = TicketChange.SCHEDULE_RETRY,
                                failsOn = ServiceUnavailableException.class),
                            @TicketsGraph.Recovery(kind = PublicationFailures.Rejected.class,
                                transition = TicketChange.RECORD_REJECTION,
                                failsOn = ProviderRejectedException.class)},
                        failsOn = InvalidResponseException.class,
                        onFailure = TicketChange.MARK_INTEGRATION_FAILED)
                    Outcome<Ticket, TicketState, TicketChange> publish(Ticket ticket);
                }
                """);
    }

    /** The sources of {@link #domainSources}, and one that javac refuses. */
    static Map<ClassName, String> uncompilableSources() {
        Map<ClassName, String> sources = domainSources();
        sources.put(new ClassName("fx.Broken"), """
                package fx;

                /** A declaration javac refuses, so the compilation of this fixture fails. */
                public final class Broken {

                    private final int count = "not a number";
                }
                """);
        return sources;
    }

    /** The program that publishes one ticket per route. */
    private static void addPublicationProgram(Map<ClassName, String> sources) {
        sources.put(PUBLICATIONS, """
                package fxr;

                import io.github.graphmaquina.api.Outcome;
                import io.github.graphmaquina.runtime.StateMachines;

                /** Publishes one ticket per declared route and prints where the failure of each one took it. */
                public final class Publications {

                    private Publications() {
                    }

                    public static void main(String[] arguments) {
                        Tickets tickets = new TicketsRuntime(
                                StateMachines.from(TicketsRuntime.graph(new TicketActions()))
                                        .state(Ticket::getStatus, Ticket::setStatus)
                                        .build());
                        for (ProviderAnswer id : ProviderAnswer.values()) {
                            Ticket ticket = new Ticket(id);
                            Outcome<Ticket, TicketState, TicketChange> outcome = tickets.publish(ticket);
                            Outcome.Failed<Ticket, TicketState, TicketChange> failed = outcome.asFailed()
                                    .orElseThrow(() -> new IllegalStateException(id + " was not routed: " + outcome));
                            if (ticket.getStatus() != failed.movedTo()) {
                                throw new IllegalStateException(id + " moved to " + failed.movedTo()
                                        + " but the ticket is " + ticket.getStatus());
                            }
                            String kind = failed.failureKind().map(Class::getSimpleName).orElse("none");
                            String cause = failed.cause()
                                    .map((Throwable error) -> error.getClass().getSimpleName())
                                    .orElse("none");
                            System.out.println("ROUTED " + id + " " + failed.failureTransition() + " "
                                    + failed.movedTo() + " kind=" + kind + " cause=" + cause);
                        }
                    }
                }
                """);
    }

    /**
     * The billing domain of sub-machines, in a package of its own: {@code fxs.Bookings} binds {@code fxs.Payments} in
     * two states, {@code DEPOSIT} and {@code BALANCE}, and finds the booking of each payment through a lookup of
     * {@code fxs.Ledger}, an instance host; {@code fxs.Billing} is the set of both machines. {@code fxs.Bookkeeping}
     * books a stay, captures its deposit and its balance, captures the deposit of a booking that was never booked,
     * and prints one line {@code BILLING <call> <status> ...} per call, then one {@code BILLING states ...} line.
     *
     * @return a mutable copy of the domain, one entry per compilation unit, keyed by qualified name
     */
    public static Map<ClassName, String> submachineSources() {
        Map<ClassName, String> sources = new LinkedHashMap<>();
        addPaymentAndBookingStates(sources);
        addPaymentEntity(sources);
        addBookingEntity(sources);
        addLedger(sources);
        addReasons(sources, new ClassName("fxs.PaymentRefusal"), """
                CAPTURED_OR_DECLINED("a payment is captured or declined")
                """);
        addPaymentMachine(sources);
        addReasons(sources, new ClassName("fxs.BookingRefusal"), """
                REQUEST_FIRST("a booking is requested first"),
                DEPOSIT_DECIDES("the deposit decides"),
                BALANCE_DECIDES("the balance decides")
                """);
        addBookingMachine(sources);
        addBillingSet(sources);
        sources.put(BOOKKEEPING_PROGRAM, BOOKKEEPING);
        return sources;
    }

    /** The states and the identified transitions of the payment and booking graphs. */
    private static void addPaymentAndBookingStates(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.PaymentStatus"), """
                package fxs;

                /** The states a payment moves through. */
                public enum PaymentStatus { PENDING, CAPTURED, DECLINED }
                """);
        sources.put(new ClassName("fxs.PaymentTransition"), """
                package fxs;

                /** The identified transitions of the payment graph. */
                public enum PaymentTransition { CAPTURE, DECLINE }
                """);
        sources.put(new ClassName("fxs.BookingStatus"), """
                package fxs;

                /** The states a booking moves through. */
                public enum BookingStatus { REQUESTED, DEPOSIT, BALANCE, CONFIRMED, CANCELLED }
                """);
        sources.put(new ClassName("fxs.BookingTransition"), """
                package fxs;

                /** The identified transitions of the booking graph. */
                public enum BookingTransition { BOOK, DEPOSIT_PAID, BALANCE_PAID, DECLINE }
                """);
    }

    /** The entity of the payment graph, the sub-machine. */
    private static void addPaymentEntity(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Payment"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the payment graph, the sub-machine; it knows no booking. */
                public final class Payment {

                    private final String id;

                    @GraphProperty
                    private PaymentStatus status = PaymentStatus.PENDING;

                    public Payment(String id) {
                        this.id = id;
                    }

                    @GraphProperty
                    public String id() {
                        return id;
                    }

                    public PaymentStatus status() {
                        return status;
                    }

                    public void status(PaymentStatus value) {
                        status = value;
                    }

                    @Override
                    public String toString() {
                        return id;
                    }
                }
                """);
    }

    /** The entity of the booking graph, the parent. */
    private static void addBookingEntity(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Booking"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphProperty;
                import java.util.Optional;

                /** The entity of the booking graph, the parent: it holds its deposit and its balance. */
                public final class Booking {

                    private final String id;

                    @GraphProperty
                    private BookingStatus status = BookingStatus.REQUESTED;

                    private final Payment deposit;

                    private final Payment balance;

                    public Booking(String id, Payment deposit, Payment balance) {
                        this.id = id;
                        this.deposit = deposit;
                        this.balance = balance;
                    }

                    @GraphProperty
                    public String id() {
                        return id;
                    }

                    public BookingStatus status() {
                        return status;
                    }

                    public void status(BookingStatus value) {
                        status = value;
                    }

                    @GraphProperty
                    public Optional<Payment> deposit() {
                        return Optional.of(deposit);
                    }

                    @GraphProperty
                    public Optional<Payment> balance() {
                        return Optional.of(balance);
                    }
                }
                """);
    }

    /** The lookup host that finds the booking of a payment. */
    private static void addLedger(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Ledger"), """
                package fxs;

                import io.github.graphmaquina.annotation.GraphLookup;
                import java.util.HashMap;
                import java.util.Map;
                import java.util.Optional;

                /** The lookup host: it finds the booking a payment is the deposit or the balance of. */
                public final class Ledger {

                    private final Map<String, Booking> deposits = new HashMap<>();

                    private final Map<String, Booking> balances = new HashMap<>();

                    public void register(Booking booking) {
                        deposits.put(booking.deposit().orElseThrow().id(), booking);
                        balances.put(booking.balance().orElseThrow().id(), booking);
                    }

                    @GraphLookup
                    public Optional<Booking> depositOf(Payment payment) {
                        return Optional.ofNullable(deposits.get(payment.id()));
                    }

                    @GraphLookup
                    public Optional<Booking> balanceOf(Payment payment) {
                        return Optional.ofNullable(balances.get(payment.id()));
                    }
                }
                """);
    }

    /** The payment machine, the child. */
    private static void addPaymentMachine(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Payments"), """
                package fxs;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxs.PaymentStatus.CAPTURED;
                import static fxs.PaymentStatus.DECLINED;
                import static fxs.PaymentStatus.PENDING;
                import static fxs.PaymentTransition.CAPTURE;
                import static fxs.PaymentTransition.DECLINE;

                /** The payment machine, the child: it ends captured or declined. */
                @GenerateGraphApi(reasons = PaymentRefusal.class)
                @PaymentsGraph.Definition(initial = PENDING, terminals = {CAPTURED, DECLINED},
                    state = PaymentRefs.Status.class, id = PaymentRefs.Id.class)
                @PaymentsGraph.StatePolicy(state = PENDING, otherwise = PaymentRefusal.CAPTURED_OR_DECLINED)
                public interface Payments extends Machine<Payment, PaymentStatus, PaymentTransition> {

                    @PaymentsGraph.Transition(id = CAPTURE, from = PENDING, to = CAPTURED)
                    Outcome<Payment, PaymentStatus, PaymentTransition> capture(Payment payment);

                    @PaymentsGraph.Transition(id = DECLINE, from = PENDING, to = DECLINED)
                    Outcome<Payment, PaymentStatus, PaymentTransition> decline(Payment payment);
                }
                """);
    }

    /** The booking machine, the parent. */
    private static void addBookingMachine(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Bookings"), """
                package fxs;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.annotation.GraphPeers;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxs.BookingStatus.BALANCE;
                import static fxs.BookingStatus.CANCELLED;
                import static fxs.BookingStatus.CONFIRMED;
                import static fxs.BookingStatus.DEPOSIT;
                import static fxs.BookingStatus.REQUESTED;
                import static fxs.BookingTransition.BALANCE_PAID;
                import static fxs.BookingTransition.BOOK;
                import static fxs.BookingTransition.DECLINE;
                import static fxs.BookingTransition.DEPOSIT_PAID;

                /**
                 * The booking machine, the parent: its deposit runs in DEPOSIT and its balance in BALANCE, and the end
                 * of each payment selects the exit of its node.
                 */
                @GenerateGraphApi(reasons = BookingRefusal.class)
                @GraphPeers(Payments.class)
                @BookingsGraph.Definition(initial = REQUESTED, terminals = {CONFIRMED, CANCELLED},
                    state = BookingRefs.Status.class, id = BookingRefs.Id.class)
                @BookingsGraph.StatePolicy(state = REQUESTED, otherwise = BookingRefusal.REQUEST_FIRST)
                @BookingsGraph.StatePolicy(state = DEPOSIT, otherwise = BookingRefusal.DEPOSIT_DECIDES)
                @BookingsGraph.StatePolicy(state = BALANCE, otherwise = BookingRefusal.BALANCE_DECIDES)
                @BookingsGraph.Transition(id = DEPOSIT_PAID, from = DEPOSIT, to = BALANCE)
                @BookingsGraph.Transition(id = BALANCE_PAID, from = BALANCE, to = CONFIRMED)
                @BookingsGraph.Transition(id = DECLINE, from = {DEPOSIT, BALANCE}, to = CANCELLED)
                @BookingsPayments.Submachine(state = DEPOSIT, child = BookingRefs.Deposit.class,
                    parentLookup = LedgerRefs.DepositOf.class,
                    exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = DEPOSIT_PAID),
                             @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
                @BookingsPayments.Submachine(state = BALANCE, child = BookingRefs.Balance.class,
                    parentLookup = LedgerRefs.BalanceOf.class,
                    exits = {@BookingsPayments.Exit(on = PaymentStatus.CAPTURED, transition = BALANCE_PAID),
                             @BookingsPayments.Exit(on = PaymentStatus.DECLINED, transition = DECLINE)})
                public interface Bookings extends Machine<Booking, BookingStatus, BookingTransition> {

                    @BookingsGraph.Transition(id = BOOK, from = REQUESTED, to = DEPOSIT)
                    Outcome<Booking, BookingStatus, BookingTransition> book(Booking booking);
                }
                """);
    }

    /** The set of both machines. */
    private static void addBillingSet(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxs.Billing"), """
                package fxs;

                import io.github.graphmaquina.annotation.StateGraphs;
                import io.github.graphmaquina.api.Machines;

                /** The set of both machines, which builds the payment definition once for both bindings. */
                @StateGraphs
                public interface Billing extends Machines {

                    Bookings bookings();

                    Payments payments();
                }
                """);
    }

    /** Writes a self-contained domain, in a package of its own, as the sources of the test source set. */
    void writeTestDomain() throws IOException {
        Map<ClassName, String> sources = new LinkedHashMap<>();
        addTicketVocabulary(sources);
        addTicketMachine(sources);
        writeAll(directory.resolve(SourceSet.TEST.sourceRoot()), sources, StandardCharsets.UTF_8);
    }

    /** The states, the transitions and the entity of the test graph. */
    private static void addTicketVocabulary(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxt.Level"), """
                package fxt;

                /** The states a ticket moves through. */
                public enum Level { OPEN, CLOSED }
                """);
        sources.put(new ClassName("fxt.Step"), """
                package fxt;

                /** The identified transitions of the ticket graph. */
                public enum Step { RESOLVE }
                """);
        sources.put(new ClassName("fxt.Ticket"), """
                package fxt;

                import io.github.graphmaquina.annotation.GraphProperty;

                /** The entity of the test graph, with hand-written accessors. */
                public final class Ticket {

                    @GraphProperty
                    private Level status = Level.OPEN;

                    @GraphProperty
                    public String getId() {
                        return "ticket";
                    }

                    public Level getStatus() {
                        return status;
                    }

                    public void setStatus(Level value) {
                        status = value;
                    }
                }
                """);
    }

    /** The action host, the reasons and the machine of the test graph. */
    private static void addTicketMachine(Map<ClassName, String> sources) {
        sources.put(new ClassName("fxt.TicketActions"), """
                package fxt;

                import io.github.graphmaquina.annotation.GraphAction;
                import io.github.graphmaquina.api.ActionOutcome;
                import io.github.graphmaquina.api.TransitionContext;

                /** The action host of the test graph. */
                public final class TicketActions {

                    @GraphAction
                    public ActionOutcome resolve(TransitionContext<Ticket, Level, Step> context) {
                        return ActionOutcome.ok();
                    }
                }
                """);
        addReasons(sources, new ClassName("fxt.TicketRefusal"), """
                RESOLVE_FIRST("an open ticket is resolved")
                """);
        sources.put(SharedDomain.TICKETS, """
                package fxt;

                import io.github.graphmaquina.annotation.GenerateGraphApi;
                import io.github.graphmaquina.api.Machine;
                import io.github.graphmaquina.api.Outcome;

                import static fxt.Level.CLOSED;
                import static fxt.Level.OPEN;
                import static fxt.Step.RESOLVE;

                /** The machine of the test source set. */
                @GenerateGraphApi(reasons = TicketRefusal.class)
                @TicketsGraph.Definition(initial = OPEN, terminals = CLOSED,
                    state = TicketRefs.Status.class, id = TicketRefs.Id.class)
                @TicketsGraph.StatePolicy(state = OPEN, otherwise = TicketRefusal.RESOLVE_FIRST)
                public interface Tickets extends Machine<Ticket, Level, Step> {

                    @TicketsGraph.Transition(id = RESOLVE, from = OPEN, to = CLOSED,
                        action = TicketActionsRefs.Resolve.class)
                    Outcome<Ticket, Level, Step> resolve(Ticket ticket);
                }
                """);
    }

    /**
     * The sources of one project of the cross-module builds, kept once as package roots in the processor's test
     * resources, whose directory the build names in {@link BuildProperty#CROSS_MODULE}. Each {@code .java} file is
     * keyed by its qualified name, its path relative to that root without the extension, in sorted order.
     *
     * @param project the project
     * @return a mutable copy of that project's sources
     */
    @SneakyThrows
    static Map<ClassName, String> crossModuleSources(CrossModuleProject project) {
        Path root = BuildProperty.CROSS_MODULE.path().resolve(project.toString());
        Map<ClassName, String> sources = new LinkedHashMap<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path file : walk.filter((Path entry) -> entry.toString().endsWith(SOURCE_SUFFIX)).sorted().toList()) {
                String relative = root.relativize(file).toString().replace(File.separatorChar, '.');
                sources.put(new ClassName(relative.substring(0, relative.length() - SOURCE_SUFFIX.length())),
                        Files.readString(file, StandardCharsets.UTF_8));
            }
        }
        return sources;
    }

    /**
     * Writes {@code sources} under {@code src/main/java}, one file per qualified name, replacing whatever the
     * main source root held before, which is what editing a source tree does.
     *
     * @param sources the compilation units, keyed by qualified name
     * @throws IOException if the sources cannot be written
     */
    public void writeSources(Map<ClassName, String> sources) throws IOException {
        writeSources(sources, StandardCharsets.UTF_8);
    }

    /**
     * The same, with every source written in {@code encoding}, as a project that declares that encoding keeps them.
     *
     * @param sources the compilation units, keyed by qualified name
     * @param encoding the encoding the files are written in
     * @throws IOException if the sources cannot be written
     */
    public void writeSources(Map<ClassName, String> sources, Charset encoding) throws IOException {
        Path root = directory.resolve(SourceSet.MAIN.sourceRoot());
        deleteRecursively(root);
        Files.createDirectories(root);
        writeAll(root, sources, encoding);
    }

    /** Writes the shared adapter domain under {@code root}, a source root the POM does not declare by itself. */
    static void writeDomainUnder(Path root) throws IOException {
        writeAll(root, domainSources(), StandardCharsets.UTF_8);
    }

    /**
     * Writes {@code content} as it is to {@code relativePath} under the project directory, creating its directory,
     * so a test can leave a file that is not text at all.
     *
     * @param relativePath the path of the file, relative to the project directory
     * @param content the bytes of the file
     * @throws IOException if the file cannot be written
     */
    public void writeFile(Path relativePath, byte[] content) throws IOException {
        Path file = directory.resolve(relativePath);
        Files.createDirectories(file.getParent());
        Files.write(file, content);
    }

    /**
     * Writes one compilation unit under {@code src/test/java}.
     *
     * @param type the qualified name of the type
     * @param content the source text
     * @throws IOException if the source cannot be written
     */
    public void writeTestSource(ClassName type, String content) throws IOException {
        writeAll(directory.resolve(SourceSet.TEST.sourceRoot()), Map.of(type, content), StandardCharsets.UTF_8);
    }

    /** Writes {@code sources} under {@code root}, one file per qualified name, beside what it holds. */
    private static void writeAll(Path root, Map<ClassName, String> sources, Charset encoding) throws IOException {
        for (Map.Entry<ClassName, String> source : sources.entrySet()) {
            Path file = root.resolve(source.getKey().value().replace('.', '/') + SOURCE_SUFFIX);
            Files.createDirectories(file.getParent());
            Files.writeString(file, source.getValue(), encoding);
        }
    }

    /**
     * Replaces one text of the project's POM, so a test can build the same project with a compiler that is
     * configured differently.
     *
     * @param place the text to replace, which must occur exactly once
     * @param replacement the text to write in its place
     * @throws IOException if the POM cannot be rewritten
     * @throws IllegalStateException if the POM does not carry {@code place} exactly once
     */
    public void editPom(PomPlace place, String replacement) throws IOException {
        String literal = place.text();
        Path pom = directory.resolve(POM);
        String current = Files.readString(pom, StandardCharsets.UTF_8);
        int first = current.indexOf(literal);
        if (first < 0 || current.indexOf(literal, first + literal.length()) >= 0) {
            throw new IllegalStateException("the fixture POM does not carry '" + literal + "' exactly once");
        }
        Files.writeString(pom, current.replace(literal, replacement), StandardCharsets.UTF_8);
    }

    /**
     * Rewrites the path of the annotation manifest in the project's POM, which names it from the root of the file
     * system, so that the POM names it from the directory of the project.
     */
    void nameTheManifestByARelativePath() throws IOException {
        String option = "-Agraphmaquina.annotationManifest=";
        String directoryOfTheManifest = "/graphmaquina/main/";
        editPom(new PomPlace(option + "${project.build.directory}" + directoryOfTheManifest),
                option + FixtureProject.TARGET + directoryOfTheManifest);
    }

    /** The class output of the project. */
    Path classes() {
        return directory.resolve("target/classes");
    }

    /**
     * Writes {@code addition} into the project's POM right after {@code place}, which stays.
     *
     * @throws IOException if the POM cannot be rewritten
     * @throws IllegalStateException if the POM does not carry {@code place} exactly once
     */
    void addToPom(PomPlace place, String addition) throws IOException {
        editPom(place, place.text() + addition);
    }

    /**
     * Replaces the sources with the one type that carries no StateGraph marker, so the next build generates no
     * vocabulary and publishes an empty index while still compiling the project.
     *
     * @throws IOException if the sources cannot be rewritten
     */
    public void removeAllStateGraphDeclarations() throws IOException {
        Map<ClassName, String> sources = new LinkedHashMap<>();
        sources.put(SharedDomain.UNRELATED, domainSources().get(SharedDomain.UNRELATED));
        writeSources(sources);
    }

    /**
     * Runs Maven with {@code arguments}, the fixture's settings and its local repository, in the project directory,
     * merging both streams of the process in the order Maven wrote them.
     *
     * <p>Maven runs on the JDK running these tests, whatever {@code JAVA_HOME} the shell that started them
     * exported: javac compiles inside that JVM unless a build forks it, so this is the JDK every test reasons
     * about when it compares the compiler with the generator. {@code MAVEN_SKIP_RC} is set as well, so
     * {@code mvn} reads no {@code mavenrc} file, such as a {@code ~/.mavenrc} exporting another
     * {@code JAVA_HOME}.</p>
     *
     * @param arguments the goals and phases to run, and the options and properties of the build
     * @return the status and output of the build
     * @throws IOException if the process cannot be started or its output cannot be read
     * @throws IllegalStateException if {@code graphmaquina.mavenLocalRepository} is not set, or if the thread is
     *     interrupted while Maven runs, in which case the process is destroyed
     */
    public MavenResult run(MavenArgument... arguments) throws IOException {
        return run(Map.of(), arguments);
    }

    /**
     * The same, with {@code environment} added to the environment of the {@code mvn} process, so a test can give
     * the build the surroundings of a developer machine, such as a home directory of its own.
     *
     * @param environment the variables to add to the environment of the process; {@code JAVA_HOME} and
     *     {@code MAVEN_SKIP_RC}, which the fixture always sets, keep the fixture's values
     * @param arguments the goals and phases to run, and the options and properties of the build
     * @return the status and output of the build
     * @throws IOException if the process cannot be started or its output cannot be read
     * @throws IllegalStateException if {@code graphmaquina.mavenLocalRepository} is not set, or if the thread is
     *     interrupted while Maven runs, in which case the process is destroyed
     */
    public MavenResult run(Map<EnvironmentVariable, String> environment, MavenArgument... arguments)
            throws IOException {
        List<String> command = new ArrayList<>();
        command.add(System.getProperty("graphmaquina.mavenExecutable", "mvn"));
        command.add("-B");
        command.add("-s");
        command.add(settings.toString());
        command.addAll(MavenProperty.LOCAL_REPOSITORY.set(BuildProperty.LOCAL_REPOSITORY.path()).words());
        for (MavenArgument argument : arguments) {
            command.addAll(argument.words());
        }
        ProcessBuilder builder = new ProcessBuilder(command)
                .directory(directory.toFile())
                .redirectErrorStream(true);
        environment.forEach((EnvironmentVariable variable, String value) ->
                builder.environment().put(variable.name(), value));
        builder.environment().put(EnvironmentVariable.JAVA_HOME.name(), JavaHome.running().directory().toString());
        builder.environment().put(EnvironmentVariable.MAVEN_SKIP_RC.name(), "true");
        Process process = builder.start();
        String output;
        try (InputStream stream = process.getInputStream()) {
            output = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try {
            return new MavenResult(process.waitFor(), output);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            process.destroy();
            throw interruptedWhileRunning(command, interrupted);
        }
    }

    /** The failure of a run of {@code command} whose thread was interrupted while it waited for the process. */
    private static IllegalStateException interruptedWhileRunning(List<String> command,
            InterruptedException interrupted) {
        return new IllegalStateException("interrupted while running " + String.join(" ", command), interrupted);
    }

    /**
     * Runs {@code mainClass} in a JVM of the JDK running these tests, over the classes the main compilation wrote and
     * the {@code graphmaquina-core} jar the fixture build resolved into its local repository, and nothing else; run a
     * build that compiles the main sources first. The runner waits at most two minutes. On an abnormal exit, it
     * attempts to forcibly stop a live child and waits up to ten seconds for confirmed termination before removing
     * the transcript. If termination cannot be confirmed, it retains the transcript. It retains the original failure
     * and the caller's interrupt status, attaching cleanup failures as suppressed exceptions.
     *
     * @param mainClass the name of the class whose {@code main} method runs, a top-level one
     * @return everything the process printed on both of its streams, in the order it wrote them
     * @throws IOException if the process cannot be started, its output cannot be read, or its transcript cannot
     *     be removed after a successful run
     * @throws IllegalStateException if the fixture build resolved no such jar, if the process exits with a status
     *     other than {@code 0}, if it exceeds two minutes, if a live child cannot be reaped after forcible
     *     destruction, or if the thread is interrupted while it runs; the interrupted exception is retained as
     *     the cause and the thread's interrupt status is restored
     */
    public String runMain(ClassName mainClass) throws IOException {
        return runMain(mainClass, (Process ignored) -> { });
    }

    /** The same fixture runner, with a package-local test callback for the exact child {@link Process}. */
    String runMain(ClassName mainClass, Consumer<Process> onStart) throws IOException {
        return runMain(mainClass, List.of(), onStart);
    }

    /**
     * The same, over {@code classpath} after the classes the main compilation wrote and the {@code graphmaquina-core}
     * jar, so the program also reaches what this project depends on, such as the jar or the classes of a producer.
     *
     * @param mainClass the name of the class whose {@code main} method runs, a top-level one
     * @param classpath the entries that follow the main classes and the core jar, in their order
     * @return everything the process printed on both of its streams, in the order it wrote them
     * @throws IOException under the conditions of {@link #runMain(ClassName)}
     * @throws IllegalStateException under the conditions of {@link #runMain(ClassName)}
     */
    public String runMain(ClassName mainClass, List<Path> classpath) throws IOException {
        return runMain(mainClass, classpath, (Process ignored) -> { });
    }

    /** The fixture runner, over the main classes, the core jar and {@code classpath}, with {@code onStart}. */
    private String runMain(ClassName mainClass, List<Path> classpath, Consumer<Process> onStart) throws IOException {
        List<String> entries = new ArrayList<>(List.of(classes().toString(),
                coreJar().toString()));
        for (Path entry : classpath) {
            entries.add(entry.toString());
        }
        List<String> command = List.of(JavaHome.running().java().toString(),
                "-classpath", String.join(File.pathSeparator, entries), mainClass.value());
        Path transcript = Files.createTempFile(directory, TRANSCRIPT_PREFIX, ".out");
        return new ChildRun(mainClass, command, directory, transcript).run(onStart);
    }

    /** The {@code graphmaquina-core} jar the fixture build resolved into its local repository. */
    private static Path coreJar() {
        return installedJar(new Coordinates(GRAPHMAQUINA, CORE), graphmaquinaVersion());
    }

    /**
     * The jar of {@code artifact} at {@code version} in the one local repository of the fixture builds, where a
     * fixture's {@code install} puts it and where a fixture build resolves a dependency into.
     *
     * @param artifact the group and the name of the artifact
     * @param version the version of the artifact
     * @return the path of the jar
     * @throws IllegalStateException if no fixture build installed or resolved that jar
     */
    static Path installedJar(Coordinates artifact, String version) {
        String name = artifact.artifact().value();
        Path jar = Path.of(BuildProperty.LOCAL_REPOSITORY.value(), artifact.group().value().split("\\."))
                .resolve(name).resolve(version).resolve(name + '-' + version + JAR_SUFFIX);
        if (!Files.isRegularFile(jar)) {
            throw new IllegalStateException("no fixture build installed or resolved " + jar
                    + "; run a build that installs it or compiles against it first");
        }
        return jar;
    }

    /** The version every StateGraph artifact of the fixture repository is published under. */
    static String graphmaquinaVersion() {
        return BuildProperty.VERSION.value();
    }

    /**
     * The fixture's project directory.
     *
     * @return the project directory
     */
    public Path projectDirectory() {
        return directory;
    }

    /**
     * Whether {@code relativePath} exists under the project directory.
     *
     * @param relativePath a path relative to the project directory
     * @return {@code true} if the file or directory exists
     */
    public boolean exists(Path relativePath) {
        return Files.exists(directory.resolve(relativePath));
    }

    /**
     * Whether the generator wrote the carrier of the main compilation into the generated source directory: the
     * tool-internal type that holds {@code @GraphCompilation} and that the annotation processor reads.
     *
     * @return {@code true} if a generated source carries the compilation marker
     */
    @SneakyThrows
    public boolean generatedSourcesContainGraphCompilation() {
        Path carriers = carrierDirectory();
        if (!Files.isDirectory(carriers)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(carriers)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                if (Files.readString(file, StandardCharsets.UTF_8).contains(CARRIER_MARKER)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The directory the generator emits the carrier of the main compilation into. */
    private Path carrierDirectory() {
        return directory.resolve(GENERATED_SOURCES).resolve("io/github/graphmaquina/generated/bootstrap");
    }

    /**
     * The single carrier source of the main generation: the tool-internal type every generation emits, whose
     * timestamp the preparation dates past the outputs it retired.
     *
     * @return the carrier source of the main compilation
     * @throws IllegalStateException if the generation left more or fewer than one carrier source
     */
    @SneakyThrows
    public Path carrierSource() {
        Path carriers = carrierDirectory();
        try (Stream<Path> walk = Files.walk(carriers)) {
            List<Path> sources = walk.filter(Files::isRegularFile)
                    .filter(file -> file.getFileName().toString().endsWith(SOURCE_SUFFIX))
                    .toList();
            if (sources.size() != 1) {
                throw new IllegalStateException("the generation left " + sources.size() + " carrier sources"
                        + " under " + carriers + ", not one");
            }
            return sources.get(0);
        }
    }

    /**
     * Whether the project's jar carries {@code entry}.
     *
     * @param entry the jar entry name
     * @return {@code true} if the jar declares that entry
     */
    public boolean jarContains(ResourceName entry) {
        return jarEntries().contains(entry.value());
    }

    /**
     * Whether the jar carries a binary the sealed inventory of the main compilation excluded from publication,
     * which is the compilation carrier every generation produces.
     *
     * @return {@code true} if one of the excluded binaries reached the jar
     * @throws IllegalStateException if the sealed inventory excluded no binary, which leaves nothing to look for
     */
    public boolean jarContainsGraphCompilationCarrier() {
        JsonArray excluded = readJson(directory.resolve(GenerationFile.SEALED_INVENTORY.in(SourceSet.MAIN)))
                .getAsJsonArray("excludedBinaries");
        if (excluded.isEmpty()) {
            throw new IllegalStateException("the sealed inventory excluded no binary, so this fixture cannot"
                    + " tell whether the carrier reached the jar");
        }
        List<String> entries = jarEntries();
        for (JsonElement binary : excluded) {
            if (entries.contains(binary.getAsString())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The identifiers the index published inside the jar records for {@code facade}, each qualified by the
     * transition enum that types it, so a consumer's peer identifiers can be read back as the producer typed
     * them.
     *
     * @param facade the canonical name of the machine
     * @return {@code <transitionType>.<id>} for every identifier of that machine, in declaration order
     * @throws IllegalStateException if the jar carries no index, or the index declares no graph for {@code facade}
     */
    public List<String> transitionsOf(ClassName facade) {
        JsonObject model = readJarJson(EXPORTS).getAsJsonObject(IndexMember.MODEL.toString());
        for (JsonElement graph : model.getAsJsonArray(IndexMember.GRAPHS.toString())) {
            JsonObject object = graph.getAsJsonObject();
            if (object.get(IndexMember.FACADE.toString()).getAsString().equals(facade.value())) {
                List<String> transitions = new ArrayList<>();
                String type = object.get(IndexMember.TRANSITION_TYPE.toString()).getAsString();
                for (JsonElement id : object.getAsJsonArray(IndexMember.TRANSITIONS.toString())) {
                    transitions.add(type + '.' + id.getAsString());
                }
                return List.copyOf(transitions);
            }
        }
        throw new IllegalStateException("the published index declares no graph for " + facade);
    }

    /**
     * The names the index published inside the jar exports: every machine facade and every symbol.
     *
     * @return the exported names, in the order the index declares them
     */
    public List<ClassName> localExports() {
        return exports(readJarJson(EXPORTS));
    }

    /**
     * The names the index at {@code relativePath} exports, for the compilations that publish no jar.
     *
     * @param relativePath a path relative to the project directory
     * @return the exported names, in the order the index declares them
     */
    public List<ClassName> localExportsOf(Path relativePath) {
        return exports(readJson(directory.resolve(relativePath)));
    }

    /** The facades and symbols of one published index, in the order it declares them. */
    private static List<ClassName> exports(JsonObject index) {
        JsonObject model = index.getAsJsonObject(IndexMember.MODEL.toString());
        List<ClassName> exports = new ArrayList<>();
        for (JsonElement graph : model.getAsJsonArray(IndexMember.GRAPHS.toString())) {
            exports.add(new ClassName(graph.getAsJsonObject().get(IndexMember.FACADE.toString()).getAsString()));
        }
        for (JsonElement symbol : model.getAsJsonArray(IndexMember.SYMBOLS.toString())) {
            exports.add(new ClassName(symbol.getAsJsonObject().get(IndexMember.QUALIFIED_NAME.toString())
                    .getAsString()));
        }
        return List.copyOf(exports);
    }

    /**
     * The value of one member of the request the goals of {@code sourceSet} wrote, as text: a number such as
     * {@link RequestMember#RELEASE} reads as its digits.
     *
     * @param sourceSet the source set
     * @param member the member
     * @return the value the plugin encoded, as text
     */
    public String requestValue(SourceSet sourceSet, RequestMember member) {
        return readJson(directory.resolve(GenerationFile.REQUEST.in(sourceSet)))
                .get(member.toString()).getAsString();
    }

    /**
     * Whether the compilation of {@code sourceSet} left a sealed inventory: the final one is there and no
     * pending one is.
     *
     * @param sourceSet the source set
     * @return {@code true} if the inventory is sealed
     */
    public boolean inventoryIsSealed(SourceSet sourceSet) {
        return Files.isRegularFile(directory.resolve(GenerationFile.SEALED_INVENTORY.in(sourceSet)))
                && !exists(GenerationFile.PENDING_INVENTORY.in(sourceSet));
    }

    /** The names of every entry of the project's jar. */
    @SneakyThrows
    private List<String> jarEntries() {
        List<String> entries = new ArrayList<>();
        try (ZipFile jar = new ZipFile(jar().toFile(), StandardCharsets.UTF_8)) {
            for (ZipEntry entry : jar.stream().toList()) {
                entries.add(entry.getName());
            }
        }
        return entries;
    }

    /**
     * The entry {@code name} of {@code jar}.
     *
     * @throws IllegalStateException if the jar has none
     */
    static ZipEntry entryOf(ZipFile jar, ResourceName name) {
        ZipEntry entry = jar.getEntry(name.value());
        if (entry == null) {
            throw new IllegalStateException("the jar " + jar.getName() + " carries no " + name);
        }
        return entry;
    }

    /** Reads one jar entry as a JSON object. */
    @SneakyThrows
    private JsonObject readJarJson(ResourceName entry) {
        try (ZipFile jar = new ZipFile(jar().toFile(), StandardCharsets.UTF_8)) {
            ZipEntry found = entryOf(jar, entry);
            try (InputStream stream = jar.getInputStream(found);
                    Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }

    /** Reads one file of the project as a JSON object. */
    @SneakyThrows
    private static JsonObject readJson(Path file) {
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    /** The single jar the fixture's {@code package} phase produced. */
    private Path jar() {
        return directory.resolve(project.jar());
    }

    /**
     * Takes every permission on {@code directory} away, so that it cannot be listed, and tells whether it no longer can
     * be: a user who may read anything still lists it, and a file system without POSIX permissions changes nothing.
     * Where it still can be listed, its permissions are given back at once.
     *
     * @param directory the directory to lock
     * @return {@code true} if the directory can no longer be listed
     * @throws IOException if its permissions cannot be changed
     */
    public static boolean forbidListing(Path directory) throws IOException {
        if (!FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            return false;
        }
        Files.setPosixFilePermissions(directory, Set.of());
        if (directory.toFile().list() == null) {
            return true;
        }
        allowListing(directory);
        return false;
    }

    /**
     * Gives the owner of {@code directory} back every permission on it, so that it can be listed and deleted again.
     *
     * @param directory a directory {@link #forbidListing} may have locked
     * @throws IOException if its permissions cannot be changed
     */
    public static void allowListing(Path directory) throws IOException {
        Files.setPosixFilePermissions(directory, PosixFilePermissions.fromString("rwx------"));
    }

    /** Removes {@code root} and everything below it, deepest entry first; an absent root is nothing to do. */
    private static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path entry : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(entry);
            }
        }
    }

    /**
     * One run of a child JVM whose output goes to a transcript file. It waits for the child and reads what it
     * printed. However the wait ends, it then makes sure the child is gone and removes the transcript, keeping the
     * first failure and attaching the failures of the cleanup to it as suppressed exceptions.
     */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class ChildRun {

        private final ClassName mainClass;
        private final List<String> command;
        private final Path directory;
        private final Path transcript;
        private Process process;
        private boolean terminated;
        private Throwable originalFailure;

        String run(Consumer<Process> onStart) throws IOException {
            try {
                return startAndAwait(onStart);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                IllegalStateException failure = interruptedWhileRunning(command, interrupted);
                originalFailure = failure;
                throw failure;
            } catch (IOException | RuntimeException | Error failure) {
                originalFailure = failure;
                throw failure;
            } finally {
                reap();
                removeTranscript();
            }
        }

        /** Starts the child, hands it to {@code onStart} and returns what it printed once it has exited with 0. */
        private String startAndAwait(Consumer<Process> onStart) throws IOException, InterruptedException {
            process = new ProcessBuilder(command)
                    .directory(directory.toFile())
                    .redirectErrorStream(true)
                    .redirectOutput(transcript.toFile())
                    .start();
            onStart.accept(process);
            if (!process.waitFor(2, TimeUnit.MINUTES)) {
                throw new IllegalStateException(mainClass + " did not terminate within two minutes:\n"
                        + Files.readString(transcript, StandardCharsets.UTF_8));
            }
            terminated = true;
            String output = Files.readString(transcript, StandardCharsets.UTF_8);
            int status = process.exitValue();
            if (status != 0) {
                throw new IllegalStateException(mainClass + " exited with status " + status + ":\n" + output);
            }
            return output;
        }

        /** Stops a child that did not end by itself, unless it was never started or has ended. */
        private void reap() {
            if (process != null && !terminated) {
                try {
                    terminate();
                } catch (RuntimeException | Error cleanupFailure) {
                    if (originalFailure == null) {
                        originalFailure = cleanupFailure;
                        throw cleanupFailure;
                    }
                    originalFailure.addSuppressed(cleanupFailure);
                }
            }
        }

        /** Destroys the child and confirms that it ended. */
        private void terminate() {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            terminated = awaitTermination();
            if (!terminated) {
                throw new IllegalStateException(mainClass + " remained alive after forcible destruction");
            }
        }

        /** Waits up to ten seconds for the child to end, and gives the thread back its interrupt status. */
        private boolean awaitTermination() {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            boolean ended = false;
            boolean cleanupInterrupted = false;
            while (!ended) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) {
                    break;
                }
                try {
                    ended = process.waitFor(remaining, TimeUnit.NANOSECONDS);
                } catch (InterruptedException interrupted) {
                    cleanupInterrupted = true;
                }
            }
            if (cleanupInterrupted) {
                Thread.currentThread().interrupt();
            }
            return ended;
        }

        /** Removes the transcript, unless the child may still be writing to it. */
        private void removeTranscript() throws IOException {
            if (process == null || terminated) {
                try {
                    Files.deleteIfExists(transcript);
                } catch (IOException | RuntimeException | Error deletion) {
                    if (originalFailure == null) {
                        throw deletion;
                    }
                    originalFailure.addSuppressed(deletion);
                }
            }
        }
    }
}
