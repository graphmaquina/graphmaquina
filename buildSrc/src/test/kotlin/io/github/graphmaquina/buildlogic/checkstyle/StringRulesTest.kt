package io.github.graphmaquina.buildlogic.checkstyle

import com.puppycrawl.tools.checkstyle.Checker
import com.puppycrawl.tools.checkstyle.ConfigurationLoader
import com.puppycrawl.tools.checkstyle.PropertiesExpander
import com.puppycrawl.tools.checkstyle.api.AuditEvent
import com.puppycrawl.tools.checkstyle.api.AuditListener
import java.io.File
import java.nio.file.Path
import java.util.Properties
import kotlin.io.path.writeText
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

/** What the rules on Strings of the profiles in `config/checkstyle` refuse, and each thing they admit. */
class StringRulesTest {

    @TempDir
    lateinit var directory: Path

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { void run(String state) { } }",
        "class A { void run(String... states) { } }",
        "class A { A(String state) { } }",
        "class A { private String state; }",
        "class A { static final String STATE = \"new\"; }",
        "class A { java.util.List<String> states; }",
        "class A { java.util.Map<String, Integer> byState; }",
        "class A { String[] states; }",
        "record A(String state) { }",
        "record A(String value, int line) { }",
        "class A { private String value; }",
        "class A { String state() { return null; } }",
        "class A { java.util.Optional<String> state() { return null; } }",
        "class A { String value() { return null; } }",
        "class A { String nameFor(int id) { return null; } }",
        "class A { String spelling() { return null; } }",
        // The word counts as a word: "context" does not end in the word "text", nor "described" begin with a verb.
        "class A { private String context; }",
        "class A { String described() { return null; } }",
        // What a build tool or Java imposes is admitted by its whole shape, not by a part of it.
        "class A { static final String UPDATE_PROPERTY = \"a\"; }",
        "class A extends AbstractMojo { private final String goal = \"a\"; }",
        "class A { private String goal; }",
        "class A { Property<String> goal() { return null; } }",
        "abstract class A { abstract String goal(); }",
        "class OtherKey { private String name; }",
        "class FlowKey { private String code; }",
        "class FlowKey { static class Inner { private String name; } }",
    ])
    fun aStringThatStandsForATypeIsRefused(source: String) {
        assertEquals(listOf("StringAsType"), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "record StateName(String value) { @Override public String toString() { return value; } }",
        "class A { void fail(String message, String elementDescription) { } }",
        "class A { private static final String REMEDY_TEXT = \"a\"; private java.util.List<String> reasons; }",
        "class A { void parse(String stateSpelling) { } }",
        "class A { String reason() { return null; } String reasonFor(int id) { return null; } }",
        "class A { String describeState() { return null; } String render() { return null; } }",
        "class A { private String state() { return null; } }",
        "class A { @Override public String getName() { return null; } }",
        "class A { void run() { String state = null; } }",
        "class A { public static final String UPDATE_PROPERTY = \"a\"; }",
        "class A { public static final String API_CONFIGURATION_NAME = \"a\"; }",
        "class A extends AbstractMojo { private String goal; }",
        "abstract class A { @Input public String getGoal() { return null; } }",
        "abstract class A { abstract Property<String> getGoal(); }",
        "interface CallbackName { String value(); }",
        "class FlowKey { private final String name; String name() { return name; } }",
        "class MemoKey { private final String name; String name() { return name; } }",
    ])
    fun textAndWhatNothingElseCanHoldAreAdmitted(source: String) {
        assertEquals(emptyList<String>(), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { boolean is(Object a) { return \"new\".equals(a); } }",
        "class A { boolean is(Object a) { return a.equals(\"new\"); } }",
        "class A { boolean is(Object a) { return a.toString().equalsIgnoreCase(\"new\"); } }",
        "class A { int is(Object a) { switch (a.toString()) { case \"new\": return 1; default: return 0; } } }",
        "class A { int is(Object a) { return switch (a.toString()) { case \"new\" -> 1; default -> 0; }; } }",
    ])
    fun aLiteralThatDecidesIsRefused(source: String) {
        assertEquals(listOf("StringCompared"), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { Object a = \"the machine \"; Object b = \"the machine \"; }",
        "class A { Object a(Object b) { return \" is not \" + b + \" is not \"; } }",
        "class A { Object a = \"key\"; Object b = \"key\"; }",
        // Short is no reason: a digit or a letter tells one thing from another.
        "class A { Object a = \"b1\"; Object b = \"b1\"; }",
        "class A { Object a(Object b) { return \"</p>\" + b + \"</p>\"; } }",
    ])
    fun aTextWrittenTwiceIsRefused(source: String) {
        assertEquals(listOf("RepeatedString"), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { Object a = \"NEW\"; }",
        "class A { Object a = java.util.List.of(\"IN_REVIEW\"); }",
        "class A { Object a = new Object(\"NEW\"); }",
        "class A { Object a = new StateName(\"NEW\", 1); }",
        "enum A { A(\"NEW\"); A(Object a) { } }",
    ])
    fun theNameOfAConstantInALiteralIsRefused(source: String) {
        assertEquals(listOf("ConstantAsText"), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        // What only joins two values.
        "class A { Object a(Object b) { return b + \" in \" + b + \" in \" + b; } }",
        "class A { Object a(Object b) { return b + \", and \" + b + \", and \" + b; } }",
        "class A { Object a(Object b) { return \"the \" + b + \"\\n\" + \"the \" + b + \"\\n\"; } }",
        "class A { Object a(Object b) { return b + \" twice\" + b + \" twice\"; } }",
        "class A { @Named(\"a.name\") Object a; @Named(\"a.name\") Object b; @Named(\"NEW\") Object c; }",
        // No name of a constant: one letter, a word of a sentence, a directory of a version control system.
        "class A { Object a = \"A\"; Object b = \"The state NEW\"; Object c = \"CVS\"; }",
        // The one place where a name gets its type.
        "class A { Object a = new StateName(\"NEW\"); }",
    ])
    fun whatJoinsTwoValuesAndATypedNameAreAdmitted(source: String) {
        assertEquals(emptyList<String>(), refusals(source), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { boolean is(Object kind) { return kind.equals(\"new\"); } }",
        "class A { boolean is(Object kind) { return \"new\".equals(kind); } }",
        "class A { boolean is(Object[] kinds) { return kinds[0].equals(\"new\"); } }",
        "class A { int is(String kind) { switch (kind) { case \"new\": return 1; default: return 0; } } }",
        "class A { int is(String kind) { return switch (kind) { case \"new\" -> 1; default -> 0; }; } }",
    ])
    fun aVariableThatATestComparesWithALiteralIsRefused(source: String) {
        assertEquals(listOf("StringCompared"), refusals(source, Profile.TEST), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        "class A { Object a = \"NEW\"; }",
        "class A { void a() { run(\"IN_REVIEW\"); } }",
        "class A { Object a = new StateName(\"NEW\", 1); }",
    ])
    fun theNameOfAConstantInALiteralOfATestIsRefused(source: String) {
        assertEquals(listOf("ConstantAsText"), refusals(source, Profile.TEST), source)
    }

    @ParameterizedTest
    @ValueSource(strings = [
        // What an assertion expects stays written out.
        "class A { void a(Object b) { assertEquals(\"NEW\", b); assertEquals(List.of(\"NEW\", \"PAID\"), b); } }",
        // What another API answers, and punctuation.
        "class A { boolean is(Method a) { return a.getName().equals(\"handle\"); } }",
        "class A { boolean is(Method a) { return switch (a.getName()) { case \"handle\" -> true; default -> false; }; } }",
        "class A { boolean is(String line) { return line.equals(\"}\"); } }",
        // No name of a constant, and the one place where a name gets its type.
        "class A { Object a = \"BB\"; Object b = \"CVS\"; Object c = new StateName(\"NEW\"); }",
    ])
    fun whatATestExpectsAndWhatAnotherApiAnswersAreAdmitted(source: String) {
        assertEquals(emptyList<String>(), refusals(source, Profile.TEST), source)
    }

    /** The two profiles, each in the file of its name. */
    private enum class Profile(val file: File) {
        MAIN(File("../config/checkstyle/main.xml")),
        TEST(File("../config/checkstyle/test.xml")),
    }

    /** The rules on Strings of `profile` that refuse `source`, in the order of their violations. */
    private fun refusals(source: String, profile: Profile = Profile.MAIN): List<String> {
        val file: Path = directory.resolve("A.java")
        file.writeText(source)
        val found = mutableListOf<String>()
        val checker = Checker()
        try {
            checker.setModuleClassLoader(Checker::class.java.classLoader)
            checker.configure(ConfigurationLoader.loadConfiguration(
                profile.file.path, PropertiesExpander(Properties())))
            checker.addListener(Violations(found))
            checker.process(listOf(file.toFile()))
        } finally {
            checker.destroy()
        }
        return found
    }

    /** Keeps the id of the rule of each violation, and fails on what is not one, such as a source that does not parse. */
    private class Violations(private val found: MutableList<String>) : AuditListener {
        override fun auditStarted(event: AuditEvent) = Unit
        override fun auditFinished(event: AuditEvent) = Unit
        override fun fileStarted(event: AuditEvent) = Unit
        override fun fileFinished(event: AuditEvent) = Unit
        override fun addError(event: AuditEvent) {
            found.add(event.moduleId ?: event.message)
        }
        override fun addException(event: AuditEvent, failure: Throwable) = throw failure
    }
}
