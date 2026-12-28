package io.github.graphmaquina.example;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.junit.jupiter.api.Test;

/**
 * The guides quote the shop as it is: every Java block of the testing guide's pages that a link to one of the shop's
 * tests introduces appears verbatim in that test, and the first four Java blocks of the guide's page on the call's flow
 * are the shop's code, verbatim once the source's Javadoc comments are left out, each with the declaration it quotes.
 * The Java blocks of the composition page's section on sub-machines over the same entity, from its mention of
 * {@code SameEntitySubmachineTest} on, appear verbatim in that test. Every Java block of the eligibility page that a
 * link to a file of the example introduces appears verbatim in that file: the checks the shop's and the billing's
 * facades declare, and the tests that ask them. Every Java block of the automatic transitions page follows a link to a
 * source or a test of the onboarding or of the profile and appears verbatim in that file, with or without the file's
 * Javadoc comments, and so does every Java block of the choices page, after a link to a source or a test of the
 * shipment, among them its facade, and of the pages on edge kinds and guard evidence, after a link to the loan; the
 * dependency injection and persistence pages quote the loan's wiring and its derived state the same way. A
 * block may sit deeper in the source than in the guide, by whole levels of four spaces. A blank block quotes nothing,
 * so it fails. The export of the shop's order machine that the inspection page shows is the order golden, verbatim.
 */
class GuideCopiesTest {

    /** A folder this test reads, by the system property that the build gives its path in. */
    @RequiredArgsConstructor
    private enum Folder {

        DOCS("graphmaquina.docs"),
        SOURCES("graphmaquina.example.sources"),
        TESTS("graphmaquina.example.tests");

        private final String property;

        private String read(Path relativePath) throws IOException {
            return Files.readString(Path.of(System.getProperty(property)).resolve(relativePath), UTF_8);
        }
    }

    /** A page of the guide that quotes the example. */
    @RequiredArgsConstructor
    private enum Page {

        TESTING("testing.md"),
        TESTING_SAMPLES("testing-samples.md"),
        TESTING_ADVANCED("testing-advanced.md"),
        ELIGIBILITY("eligibility.md"),
        AUTOMATIC_TRANSITIONS("automatic-transitions.md"),
        CHOICES("choices.md"),
        EDGE_KINDS("edge-kinds.md"),
        GUARD_EVIDENCE("guard-evidence.md"),
        DEPENDENCY_INJECTION("dependency-injection.md"),
        COMMIT_AND_PERSISTENCE("commit-and-persistence.md"),
        CALL_FLOW("call-flow.md"),
        GRAPH_INSPECTION("graph-inspection.md"),
        COMPOSITION("composition.md");

        private final String file;

        private String read() throws IOException {
            return Folder.DOCS.read(Path.of(file));
        }

        /** Where a block that starts at {@code line} is, as a failure of this test says it. */
        private String at(int line) {
            return this + ":" + line;
        }

        @Override
        public String toString() { return "docs/" + file; }
    }

    /** A Java block of the guide's section on the call's flow: the shop's source it quotes, and its declaration. */
    private record Quote(Path source, String declaration) { }

    /**
     * A Java block of a guide that a link introduces: what the link names, which is a file of the example or one of the
     * shop's tests, the line the block starts at, and its code.
     */
    private record TestQuote(Path source, int start, String code) { }

    private static final List<Page> TESTING_PAGES =
            List.of(Page.TESTING, Page.TESTING_SAMPLES, Page.TESTING_ADVANCED);
    private static final List<Class<?>> SHOP_TESTS =
            List.of(OrderFlowTest.class, TestingApiTest.class, DiagramsTest.class, GraphContractsTest.class);
    /** A link to one of the tests of the shop, which names the test and not its file. */
    private static final Pattern LINK = Pattern.compile("\\[(" + SHOP_TESTS.stream().map(Class::getSimpleName)
            .collect(Collectors.joining("|")) + ")\\]\\(");
    private static final String EXAMPLE_PACKAGE = "java/io/github/graphmaquina/example/";
    /** The example's sources and its tests, below the module's {@code src} directory. */
    private static final Path MAIN = Path.of("main", EXAMPLE_PACKAGE);
    private static final Path TEST = Path.of("test", EXAMPLE_PACKAGE);
    private static final Pattern EXAMPLE_LINK = linkTo("");
    /** The files the eligibility page quotes: the two facades that declare checks, and the two tests that ask them. */
    private static final Set<Path> ELIGIBILITY_SOURCES = Set.of(
            MAIN.resolve("order/Orders.java"), MAIN.resolve("billing/Payments.java"),
            TEST.resolve("EligibilityTest.java"), TEST.resolve("billing/BookingFlowTest.java"));
    /**
     * The Java blocks of the eligibility page that a link to a file of the example introduces: eight of its thirteen,
     * the other five being those that GuideOutcomeFragmentsTest, in graphmaquina-test, compiles.
     */
    private static final int ELIGIBILITY_QUOTES = 8;
    /** A link to a source or a test of the onboarding or the profile, which the automatic transitions page quotes. */
    private static final Pattern ONBOARDING_LINK = linkTo("(?:onboarding|profile)/");
    /** A link to a source or a test of the shipment, which the choices page quotes. */
    private static final Pattern SHIPMENT_LINK = linkTo("shipment/");
    /** The shipment's facade, whose declaration of the choice the choices page quotes. */
    private static final Path SHIPMENTS = MAIN.resolve("shipment/Shipments.java");
    /** A link to a source or a test of the loan, which the pages on edge kinds and guard evidence quote. */
    private static final Pattern LOAN_LINK = linkTo("loan/");
    /** Each page that quotes the loan, with the file of the loan it is about. */
    private static final Map<Page, Path> LOAN_PAGES = Map.of(
            Page.EDGE_KINDS, MAIN.resolve("loan/Loans.java"),
            Page.GUARD_EVIDENCE, MAIN.resolve("loan/LoanGuards.java"),
            Page.DEPENDENCY_INJECTION, MAIN.resolve("loan/LoanWiring.java"),
            Page.COMMIT_AND_PERSISTENCE, TEST.resolve("loan/DerivedStateTest.java"));
    /** The pages whose every Java block quotes the loan. */
    private static final Set<Page> LOAN_ONLY_PAGES = Set.of(Page.EDGE_KINDS, Page.GUARD_EVIDENCE);
    private static final Pattern JAVADOC = Pattern.compile("\n[ \t]*/\\*\\*.*?\\*/", Pattern.DOTALL);
    private static final Pattern JAVA_BLOCK = Pattern.compile("```java\n(.*?)```", Pattern.DOTALL);
    /** The inspection page's export of the shop's order machine: the text block right after its introduction. */
    private static final Pattern ORDER_EXPORT =
            Pattern.compile("The shop's order machine exports as:\n\n```text\n(.*?)```", Pattern.DOTALL);

    /**
     * A link to a file of the example, which names its path below the module's {@code src} directory. Below the
     * example's package, that path starts with what {@code folderExpression} matches.
     */
    private static Pattern linkTo(String folderExpression) {
        return Pattern.compile("\\]\\(\\.\\./graphmaquina-example/src/((?:main|test)/" + EXAMPLE_PACKAGE
                + folderExpression + "[^)]+\\.java)\\)");
    }

    /** Reads the example's file that {@code quote} names: a source of {@code main}, or a test of {@code test}. */
    private static String readSource(TestQuote quote) throws IOException {
        Path source = quote.source();
        return source.startsWith(MAIN) ? Folder.SOURCES.read(MAIN.relativize(source))
                : Folder.TESTS.read(TEST.relativize(source));
    }

    /** {@code block} with each of its lines that is not blank indented by {@code spaces} spaces. */
    private static String indented(String block, int spaces) {
        String indent = " ".repeat(spaces);
        StringBuilder text = new StringBuilder();
        for (String line : block.split("\n", -1)) {
            text.append(line.isBlank() ? line : indent + line).append('\n');
        }
        return text.substring(0, text.length() - 1);
    }

    /** Whether {@code source} holds {@code block} at one of the given depths. */
    private static boolean holds(String source, String block, int... depths) {
        for (int depth : depths) {
            if (source.contains(indented(block, depth))) {
                return true;
            }
        }
        return false;
    }

    @Test
    void theTestingGuideQuotesTheShopsTestsVerbatim() throws IOException {
        List<String> missing = new ArrayList<>();
        int quoted = 0;
        for (Page page : TESTING_PAGES) {
            List<TestQuote> quotes = new TestQuoteReader(LINK).read(page.read());
            quoted += quotes.size();
            for (TestQuote quote : quotes) {
                String source = Folder.TESTS.read(Path.of(quote.source() + ".java"));
                if (quote.code().isBlank() || !holds(source, quote.code(), 0, 4, 8, 12)) {
                    missing.add(page.at(quote.start()) + " " + quote.source());
                }
            }
        }
        assertTrue(quoted > 0, "no block of the testing guide quotes a test of the shop");
        assertEquals(List.of(), missing);
    }

    /**
     * The eligibility page quotes the checks of {@code Orders} and {@code Payments} and the tests that ask them, each
     * block after a link to the file it comes from, and it quotes every one of those four files, in eight blocks.
     */
    @Test
    void theEligibilityPageQuotesTheExampleVerbatim() throws IOException {
        List<TestQuote> quotes = new TestQuoteReader(EXAMPLE_LINK).read(Page.ELIGIBILITY.read());
        List<String> missing = new ArrayList<>();
        for (TestQuote quote : quotes) {
            if (quote.code().isBlank() || !holds(readSource(quote), quote.code(), 0, 4, 8, 12)) {
                missing.add(Page.ELIGIBILITY.at(quote.start()) + " " + quote.source());
            }
        }
        assertEquals(ELIGIBILITY_QUOTES, quotes.size());
        assertEquals(ELIGIBILITY_SOURCES, quotes.stream().map(TestQuote::source).collect(Collectors.toSet()));
        assertEquals(List.of(), missing);
    }

    /**
     * Whether {@code source} holds {@code block} at one of the depths a guide may drop, as it is or once its Javadoc
     * comments are left out.
     */
    private static boolean quotes(String source, String block) {
        return holds(source, block, 0, 4, 8, 12) || holds(JAVADOC.matcher(source).replaceAll(""), block, 0, 4, 8, 12);
    }

    /**
     * Every Java block of the automatic transitions page follows a link to a source or a test of the onboarding or of
     * the profile, so the page quotes as many files as it has Java blocks, and each block appears verbatim in the file
     * it follows.
     */
    @Test
    void theAutomaticTransitionsPageQuotesTheOnboardingVerbatim() throws IOException {
        String page = Page.AUTOMATIC_TRANSITIONS.read();
        List<TestQuote> quotes = new TestQuoteReader(ONBOARDING_LINK).read(page);
        List<String> missing = new ArrayList<>();
        for (TestQuote quote : quotes) {
            if (quote.code().isBlank() || !quotes(readSource(quote), quote.code())) {
                missing.add(Page.AUTOMATIC_TRANSITIONS.at(quote.start()) + " " + quote.source());
            }
        }
        assertFalse(quotes.isEmpty(), "no Java block of the page follows a link to the onboarding or the profile");
        assertEquals(JAVA_BLOCK.matcher(page).results().count(), (long) quotes.size(),
                "a Java block of the page follows no link to the onboarding or the profile");
        assertEquals(List.of(), missing);
    }

    /**
     * Every Java block of the choices page follows a link to a source or a test of the shipment, the facade among them,
     * so the page quotes as many files as it has Java blocks, and each block appears verbatim in the file it follows.
     */
    @Test
    void theChoicesPageQuotesTheShipmentVerbatim() throws IOException {
        String page = Page.CHOICES.read();
        List<TestQuote> quotes = new TestQuoteReader(SHIPMENT_LINK).read(page);
        List<String> missing = new ArrayList<>();
        for (TestQuote quote : quotes) {
            if (quote.code().isBlank() || !quotes(readSource(quote), quote.code())) {
                missing.add(Page.CHOICES.at(quote.start()) + " " + quote.source());
            }
        }
        assertTrue(quotes.stream().anyMatch((TestQuote quote) -> quote.source().equals(SHIPMENTS)),
                "no Java block of the page quotes the shipment's facade");
        assertEquals(JAVA_BLOCK.matcher(page).results().count(), (long) quotes.size(),
                "a Java block of the page follows no link to the shipment");
        assertEquals(List.of(), missing);
    }

    /**
     * The pages written over the loan quote it as it is: every Java block of the edge kinds page and of the guard
     * evidence page follows a link to a source or a test of the loan and appears verbatim in that file, with or without
     * its Javadoc comments, and so does each block of the dependency injection page and of the persistence page that a
     * link to the loan introduces. Each page quotes the file it is about.
     */
    @Test
    void thePagesOnTheLoanQuoteItVerbatim() throws IOException {
        List<String> missing = new ArrayList<>();
        for (Map.Entry<Page, Path> page : LOAN_PAGES.entrySet()) {
            missing.addAll(loanQuoteProblems(page.getKey(), page.getValue()));
        }
        assertEquals(List.of(), missing);
    }

    /**
     * What is wrong with the loan quotes of {@code page}, which is about the loan's file {@code about}: each block
     * that is not verbatim, no quote of {@code about}, and, on a page whose every Java block quotes the loan, a block
     * that follows no link to it.
     */
    private static List<String> loanQuoteProblems(Page page, Path about) throws IOException {
        String text = page.read();
        List<TestQuote> quotes = new TestQuoteReader(LOAN_LINK).read(text);
        List<String> missing = new ArrayList<>(unquoted(page, quotes));
        if (quotes.stream().noneMatch((TestQuote quote) -> quote.source().equals(about))) {
            missing.add(page + " quotes nothing of " + about);
        }
        long blocks = JAVA_BLOCK.matcher(text).results().count();
        if (LOAN_ONLY_PAGES.contains(page) && blocks != quotes.size()) {
            missing.add(page + " has a Java block that follows no link to the loan");
        }
        return missing;
    }

    /** Each of {@code quotes}, blocks of {@code page}, that is blank or not verbatim in the file it follows. */
    private static List<String> unquoted(Page page, List<TestQuote> quotes) throws IOException {
        List<String> missing = new ArrayList<>();
        for (TestQuote quote : quotes) {
            if (quote.code().isBlank() || !quotes(readSource(quote), quote.code())) {
                missing.add(page.at(quote.start()) + " " + quote.source());
            }
        }
        return missing;
    }

    @Test
    void theGuideQuotesTheShopsFlowCodeVerbatim() throws IOException {
        Matcher blocks = JAVA_BLOCK.matcher(Page.CALL_FLOW.read());
        Path itemActions = Path.of("item/ItemActions.java");
        List<Quote> quotes = List.of(new Quote(Path.of("ShopFlow.java"), "public final class ShopFlow {"),
                new Quote(Path.of("order/OrderActions.java"), "public ActionOutcome cancel("),
                new Quote(itemActions, "public ActionOutcome restock("),
                new Quote(itemActions, "public void applyRestock("));
        List<String> missing = new ArrayList<>();
        for (Quote quote : quotes) {
            assertTrue(blocks.find(), "the page holds fewer than four Java blocks");
            String code = JAVADOC.matcher(Folder.SOURCES.read(quote.source())).replaceAll("");
            String block = blocks.group(1);
            if (!block.contains(quote.declaration()) || !holds(code, block, 0, 4)) {
                missing.add(quote.source() + " " + quote.declaration());
            }
        }
        assertEquals(List.of(), missing);
    }

    @Test
    void theInspectionGuideShowsTheOrderGoldenVerbatim() throws IOException {
        Matcher export = ORDER_EXPORT.matcher(Page.GRAPH_INSPECTION.read());
        assertTrue(export.find(), "the inspection page no longer shows the export of the order machine");
        try (InputStream golden = GuideCopiesTest.class.getResourceAsStream("/" + Golden.ORDER.resource())) {
            assertEquals(new String(golden.readAllBytes(), UTF_8), export.group(1));
        }
    }

    @Test
    void theGuideQuotesTheSameEntitySubmachineTestVerbatim() throws IOException {
        String guide = Page.COMPOSITION.read();
        int mention = guide.indexOf("`SameEntitySubmachineTest`");
        assertTrue(mention >= 0, "the composition page no longer names SameEntitySubmachineTest");
        int sectionEnd = guide.indexOf("\n## ", mention);
        Matcher blocks = JAVA_BLOCK.matcher(guide).region(mention, sectionEnd < 0 ? guide.length() : sectionEnd);
        String source = Folder.TESTS.read(Path.of("billing/SameEntitySubmachineTest.java"));
        List<String> quoted = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        while (blocks.find()) {
            String where = Page.COMPOSITION.at(guide.substring(0, blocks.start()).split("\n", -1).length);
            quoted.add(where);
            if (blocks.group(1).isBlank() || !holds(source, blocks.group(1), 0, 4, 8, 12)) {
                missing.add(where + " SameEntitySubmachineTest");
            }
        }
        assertFalse(quoted.isEmpty(), "no Java block follows the guide's mention of SameEntitySubmachineTest");
        assertEquals(List.of(), missing);
    }

    /**
     * Reads a guide line by line. The first link of a line outside a code block that {@code link} matches names, as
     * its first group, the file that the Java blocks after it quote, up to the next link or heading; a heading is any
     * line that starts with {@code #}, even inside a code block.
     */
    @RequiredArgsConstructor(access = AccessLevel.PACKAGE)
    private static final class TestQuoteReader {

        private final Pattern link;
        private final List<TestQuote> quotes = new ArrayList<>();
        private final List<String> block = new ArrayList<>();
        private Optional<Path> source = Optional.empty();
        private boolean inBlock;
        private boolean isJava;
        private int start;

        List<TestQuote> read(String guide) {
            List<String> lines = List.of(guide.split("\n", -1));
            for (int index = 0; index < lines.size(); index++) {
                accept(index, lines.get(index));
            }
            return quotes;
        }

        private void accept(int index, String line) {
            if (line.startsWith("#")) {
                source = Optional.empty();
            }
            if (!inBlock) {
                scanOutsideBlock(index, line);
            } else if (line.startsWith("```")) {
                closeBlock();
            } else {
                block.add(line);
            }
        }

        private void scanOutsideBlock(int index, String line) {
            Matcher found = link.matcher(line);
            if (found.find()) {
                source = Optional.of(Path.of(found.group(1)));
            }
            if (line.startsWith("```")) {
                inBlock = true;
                isJava = line.startsWith("```java");
                block.clear();
                start = index + 1;
            }
        }

        private void closeBlock() {
            inBlock = false;
            if (isJava && source.isPresent()) {
                quotes.add(new TestQuote(source.get(), start, String.join("\n", block)));
            }
        }
    }
}
