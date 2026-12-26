package io.github.graphmaquina.maven;

import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.MojoExecution;
import org.apache.maven.plugin.PluginParameterExpressionEvaluator;
import org.apache.maven.plugin.descriptor.MojoDescriptor;
import org.codehaus.plexus.component.configurator.expression.ExpressionEvaluationException;
import org.codehaus.plexus.util.xml.Xpp3Dom;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.TreeMap;

/**
 * The parameters of one execution of {@code maven-compiler-plugin}, each read the way Maven itself resolves it: the
 * effective configuration of the execution first — the one Maven merged the configuration the plugin declares for all
 * of its executions into, where what the execution declares itself, a list included, wins over the plugin's — and then
 * the user property the parameter is bound to, from the command line, from the properties of the JVM and from the
 * properties of the project, in that order. Reading only the XML would miss a project that configures its compiler
 * entirely through {@code maven.compiler.*} properties, which is a common and fully supported way to write a POM.
 *
 * <p>Every value is read as Maven evaluates it for the compiler, through Maven's own evaluator of plugin parameters, so
 * an expression the effective model leaves for that evaluator, such as {@code ${session.executionRootDirectory}}, is
 * completed before the value is compared with anything or handed to the generator. {@link CompilerConfiguration} checks
 * what these settings make the compiler do.</p>
 */
final class CompilerSettings {

    /** The compilation these settings are read for, which takes parameters of its own over some of the main one. */
    private final CompilerExecution execution;

    /** The effective configuration of the execution, as the project model carries it; empty when it declares none. */
    private final Optional<Xpp3Dom> configuration;

    /** The properties Maven looks a user property up in, in its order. */
    private final List<Properties> properties;

    /** Maven's own evaluator of plugin parameters, over the session of this build. */
    private final PluginParameterExpressionEvaluator evaluator;

    /**
     * Reads the settings of one execution of the compiler.
     *
     * @param execution the compilation the execution runs
     * @param configuration the effective configuration of the execution, as the project model carries it
     * @param properties the properties a user property is looked up in, in order
     * @param session the session the expressions of the values are evaluated over
     */
    CompilerSettings(CompilerExecution execution, Optional<Xpp3Dom> configuration, List<Properties> properties,
            MavenSession session) {
        this.execution = execution;
        this.configuration = configuration;
        this.properties = List.copyOf(properties);
        // Maven evaluates the parameters of the compiler against the execution of the compiler, which this plugin
        // cannot see: an execution of no goal cannot complete an expression about the running goal or its plugin,
        // which evaluated(String) then keeps as it is written.
        this.evaluator = new PluginParameterExpressionEvaluator(session, new MojoExecution(new MojoDescriptor()));
    }

    /**
     * The value of one {@code String} or {@code boolean} compiler parameter, and where the build set it: the effective
     * configuration of this execution, then the property the parameter is bound to, as the next method reads them.
     */
    Optional<Setting> setting(CompilerParameter parameter) {
        return setting(parameter, String.class);
    }

    /**
     * The value of one compiler parameter of {@code type}, and where the build set it: the effective configuration of
     * this execution, then the property the parameter is bound to, when it is bound to one. Either value is evaluated
     * as Maven evaluates it for that parameter, as {@link #evaluated(String, Class)} describes; one that evaluates to
     * nothing counts as unset.
     */
    Optional<Setting> setting(CompilerParameter parameter, Class<?> type) {
        return configured(parameter, type)
            .or(() -> parameter.property().flatMap((UserProperty property) -> property(property, type)));
    }

    /** Whether the {@code boolean} parameter {@code parameter}, off by default, is set and on. */
    boolean isOn(CompilerParameter parameter) {
        return setting(parameter).filter((Setting set) -> set.value().isTrue()).isPresent();
    }

    /** One setting only the test compilation reads, as {@link #setting} reads it; empty for the main one. */
    Optional<Setting> testSetting(CompilerParameter parameter) {
        return execution == CompilerExecution.TEST ? setting(parameter) : Optional.empty();
    }

    /**
     * The encoding this compilation is configured with: {@code <encoding>} or the {@code encoding} property, else
     * {@code project.build.sourceEncoding}, the default maven-compiler-plugin gives that parameter.
     */
    Optional<Setting> encoding() {
        return setting(CompilerParameter.ENCODING).or(() -> property(UserProperty.SOURCE_ENCODING, String.class));
    }

    /**
     * The value of one compiler parameter of {@code type} the effective configuration sets, evaluated as Maven
     * evaluates it for that parameter, as {@link #evaluated(String, Class)} describes, and how that configuration
     * spells it; empty when it is unset or evaluates to nothing.
     */
    private Optional<Setting> configured(CompilerParameter parameter, Class<?> type) {
        return written(parameter).flatMap((SettingValue written) -> evaluated(written.value(), type)
            .map((SettingValue configured) -> new Setting("<" + parameter + '>' + written + "</" + parameter + '>',
                configured)));
    }

    /**
     * The value of one property a compiler parameter of {@code type} is bound to, and where the build set it, from
     * the command line, from the properties of the JVM and from the properties of the project, in that order. Maven
     * evaluates a value it reads there for a parameter when the value holds an expression {@code ${...}}, such as
     * {@code ${session.executionRootDirectory}}, and only then: such a value is evaluated as
     * {@link #evaluated(String, Class)} describes, and one that evaluates to nothing counts as unset.
     */
    private Optional<Setting> property(UserProperty property, Class<?> type) {
        for (Properties candidates : properties) {
            String value = candidates.getProperty(property.value());
            if (value != null && !value.isBlank()) {
                SettingValue written = new SettingValue(value.strip());
                Optional<SettingValue> resolved = written.holdsExpression()
                    ? evaluated(written.value(), type)
                    : Optional.of(written);
                return resolved.map((SettingValue evaluated) -> new Setting(property + "=" + written, evaluated));
            }
        }
        return Optional.empty();
    }

    /**
     * The value of {@code parameter} in the effective configuration of this execution, as the effective model writes
     * it, before Maven evaluates it.
     */
    Optional<SettingValue> written(CompilerParameter parameter) {
        return element(parameter).map(Xpp3Dom::getValue).filter((String text) -> !text.isBlank())
            .map((String text) -> new SettingValue(text.strip()));
    }

    /** The element that sets {@code parameter} in the effective configuration of this execution. */
    Optional<Xpp3Dom> element(CompilerParameter parameter) {
        return configuration.map((Xpp3Dom declared) -> declared.getChild(parameter.toString()));
    }

    /**
     * The text of one element, evaluated as {@link #evaluated} evaluates it; empty when the element has no text or its
     * text evaluates to nothing.
     */
    Optional<SettingValue> valueOf(Xpp3Dom element) {
        return Optional.ofNullable(element.getValue()).flatMap((String text) -> evaluated(text.strip()));
    }

    /**
     * The values Maven gives one array or collection parameter of the effective configuration of this execution,
     * as the sisu-plexus configurator of Maven 3.9.12 converts it: when the element has text, that text evaluated as
     * {@link #evaluated} evaluates it, then split on every comma, empty parts included; else the text of each child
     * element, in order. Each value is then evaluated as {@link #evaluated} evaluates it, as that configurator
     * evaluates every value of the list again, and one that is empty, or that evaluates to nothing, becomes
     * {@code null} there and is empty here. So an expression the effective model leaves for that configurator, such as
     * one of {@code ${session}}, is completed before the values are read.
     *
     * @return the values, empty when the configuration has no such element, or when its text evaluates to nothing,
     *     being one expression naming an object Maven does not take for a {@code String}, such as
     *     {@code ${project.compileSourceRoots}}
     */
    Optional<List<Optional<SettingValue>>> values(CompilerParameter parameter) {
        Optional<Xpp3Dom> declared = element(parameter);
        if (declared.isEmpty()) {
            return Optional.empty();
        }
        List<Optional<SettingValue>> values = new ArrayList<>();
        String text = declared.get().getValue();
        if (text != null && !text.isEmpty()) {
            Optional<SettingValue> evaluatedText = evaluated(text);
            if (evaluatedText.isEmpty()) {
                return Optional.empty();
            }
            // The configurator splits an empty text into no value at all.
            if (!evaluatedText.get().value().isEmpty()) {
                for (String part : evaluatedText.get().value().split(",", -1)) {
                    values.add(listed(part));
                }
            }
        } else {
            for (Xpp3Dom child : declared.get().getChildren()) {
                values.add(Optional.ofNullable(child.getValue()).flatMap(this::listed));
            }
        }
        return Optional.of(List.copyOf(values));
    }

    /** One value of a list parameter, evaluated: empty when its text is, or evaluates to nothing. */
    private Optional<SettingValue> listed(String text) {
        return text.isEmpty() ? Optional.empty() : evaluated(text);
    }

    /**
     * The compiler arguments of the effective configuration of this execution, as maven-compiler-plugin 3.15.0
     * adds them to the arguments of the compiler: the entries of the deprecated {@code <compilerArguments>} map, by
     * key, each key once with its last value, since Maven converts that element into a sorted map; then
     * {@code <compilerArgument>}; then the values of {@code <compilerArgs>}, as {@link #values} reads and
     * evaluates them, an empty one left out. The test compilation takes {@code <testCompilerArguments>} and
     * {@code <testCompilerArgument>} over the first two when they are set. Each entry of the map gives its key,
     * prefixed with a dash unless it starts with one, then its value unless that is empty; a key that then starts
     * with {@code -A} and has a value gives the single argument {@code key=value} instead. Each value is evaluated
     * first, as Maven evaluates the parameters it hands the compiler, which {@link #evaluated} describes: a value of
     * the map that evaluates to nothing leaves its key alone, and {@code <compilerArgument>} or a value of
     * {@code <compilerArgs>} that evaluates to nothing or to an empty text gives no argument, since
     * plexus-compiler-javac passes no empty argument to javac.
     */
    JavacArguments arguments() {
        List<JavacArgument> arguments = new ArrayList<>();
        Optional<Xpp3Dom> testMap = execution == CompilerExecution.TEST
            ? element(CompilerParameter.TEST_COMPILER_ARGUMENTS)
            : Optional.empty();
        testMap.or(() -> element(CompilerParameter.COMPILER_ARGUMENTS))
            .ifPresent((Xpp3Dom map) -> arguments.addAll(mapped(map)));
        Optional<SettingValue> testArgument = execution == CompilerExecution.TEST
            ? written(CompilerParameter.TEST_COMPILER_ARGUMENT)
            : Optional.empty();
        List<Optional<SettingValue>> values = new ArrayList<>();
        values.add(testArgument.or(() -> written(CompilerParameter.COMPILER_ARGUMENT))
            .flatMap((SettingValue written) -> evaluated(written.value())));
        values.addAll(values(CompilerParameter.COMPILER_ARGS).orElse(List.of()));
        for (Optional<SettingValue> value : values) {
            value.filter((SettingValue argument) -> !argument.value().isEmpty())
                .ifPresent((SettingValue argument) -> arguments.add(new JavacArgument(argument.value())));
        }
        return new JavacArguments(arguments);
    }

    /** The arguments the entries of a {@code <compilerArguments>} map give, sorted by name as Maven sorts them. */
    private List<JavacArgument> mapped(Xpp3Dom map) {
        Map<String, String> entries = new TreeMap<>();
        for (Xpp3Dom entry : map.getChildren()) {
            String text = entry.getValue();
            entries.put(entry.getName(), text == null || text.isEmpty() ? ""
                : evaluated(text).map(SettingValue::value).orElse(""));
        }
        List<JavacArgument> arguments = new ArrayList<>();
        for (Map.Entry<String, String> entry : entries.entrySet()) {
            String key = entry.getKey().startsWith("-") ? entry.getKey() : '-' + entry.getKey();
            if (key.startsWith("-A") && !entry.getValue().isEmpty()) {
                arguments.add(new JavacArgument(key + '=' + entry.getValue()));
                continue;
            }
            arguments.add(new JavacArgument(key));
            if (!entry.getValue().isEmpty()) {
                arguments.add(new JavacArgument(entry.getValue()));
            }
        }
        return arguments;
    }

    /**
     * The {@code -proc:} option javac takes for this compilation, the last one it is given: the last {@code -proc:}
     * compiler argument, else {@code <proc>} or its property, which maven-compiler-plugin 3.15.0 passes as
     * {@code -proc:<value>} ahead of the compiler arguments.
     *
     * @return how the build spells that option, and its value; empty when the build sets none
     */
    Optional<Setting> processing() {
        List<Setting> given = arguments().all(JoinedJavacOption.PROCESSING);
        return given.isEmpty() ? setting(CompilerParameter.PROC) : Optional.of(given.get(given.size() - 1));
    }

    /** {@code spelling} as Maven configures a {@code String} parameter of the compiler with it, as described below. */
    private Optional<SettingValue> evaluated(String spelling) {
        return evaluated(spelling, String.class);
    }

    /**
     * {@code spelling} as Maven configures a parameter of the compiler of {@code type} with it, as far as that can be
     * told when {@code generate} runs: evaluated for that type by Maven's own evaluator of plugin parameters. A
     * {@code boolean} parameter is evaluated as a {@code String}, which gives the same text, since that evaluator
     * takes a {@code Boolean} for either type. That completes what the effective model leaves for it, such as
     * {@code ${settings.localRepository}} or {@code ${session.executionRootDirectory}}. It keeps {@code $${...}} as
     * the text {@code ${...}}, and turns {@code $$} into {@code $} only after the last {@code ${...}} of the value, or
     * in the whole value when it holds none. An expression it cannot complete within a longer value stays as it is
     * written. A value that is one expression naming an object Maven does not take for that type, such as
     * {@code ${project.file}} for a {@code String}, evaluates to nothing, as it does whenever Maven evaluates it; one
     * naming a file, for a {@code File}, evaluates to its path. A value that is one expression the evaluator cannot
     * complete stays as it is written instead: Maven evaluates the parameters of the compiler only when the compiler
     * runs, after a plugin bound to a later phase may have set a property, and against the execution of the compiler,
     * which this plugin cannot see, so an expression about the running goal or its plugin, such as
     * {@code ${plugin.version}}, completes there and not here. So does a value the evaluator fails on.
     *
     * @return the evaluated value, empty when Maven evaluates it to nothing whenever it evaluates it
     */
    private Optional<SettingValue> evaluated(String spelling, Class<?> type) {
        try {
            Object typed = evaluator.evaluate(spelling, type);
            if (typed instanceof File file) {
                return Optional.of(new SettingValue(file.getPath()));
            }
            if (typed != null) {
                return Optional.of(new SettingValue(String.valueOf(typed)));
            }
            // Typed, the evaluator gives nothing both for an expression it cannot complete and for one naming an
            // object it does not take for that type; untyped, it gives that object.
            return evaluator.evaluate(spelling) == null
                ? Optional.of(new SettingValue(spelling))
                : Optional.empty();
        } catch (ExpressionEvaluationException | RuntimeException unevaluable) {
            return Optional.of(new SettingValue(spelling));
        }
    }
}
