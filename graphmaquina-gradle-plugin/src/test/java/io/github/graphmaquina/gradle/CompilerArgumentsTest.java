package io.github.graphmaquina.gradle;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the plugin understands of the arguments a build gives javac. It judges only the spellings it knows, exactly as
 * javac spells them, and says of any other that it does not know it, so that javac is the one to refuse it.
 */
class CompilerArgumentsTest {

    /** The last occurrence that carries a value wins, as it does in javac. */
    @Test
    void readsTheLastValueOfAnOption() {
        assertEquals(Optional.of("21"),
                JavacOption.RELEASE.lastValueText(List.of("--release", "17", "--release", "21")));
        assertEquals(Optional.of("17"), JavacOption.RELEASE.lastValueText(List.of("--release=17", "--release")));
        assertEquals(Optional.of("--release"), JavacOption.ENCODING.lastValueText(List.of("-encoding", "--release")));
        assertEquals(Optional.empty(), JavacOption.ENCODING.lastValueText(List.of("-Encoding", "UTF-8")));
    }

    /** Only {@code --release} takes its value after an equals sign. */
    @Test
    void readsAValueJoinedToTheOptionOnlyWhereJavacDoes() {
        assertEquals(Optional.of(""), JavacOption.RELEASE.lastValueText(List.of("--release=")));
        assertEquals(Optional.empty(), JavacOption.ENCODING.lastValueText(List.of("-encoding=UTF-8")));
    }

    /** Gradle's list of compiler arguments admits {@code null}, which is neither an option nor a value. */
    @Test
    void readsPastAnArgumentThatIsNull() {
        assertEquals(Optional.of("21"), JavacOption.RELEASE.lastValueText(Arrays.asList(null, "--release", "21")));
        assertEquals(Optional.empty(), JavacOption.ENCODING.lastValueText(
                Arrays.asList("-encoding", "UTF-8", "-encoding", null)));
    }

    /** The last {@code -proc:} argument stands, as the build spelled it, whether or not the plugin knows its mode. */
    @Test
    void keepsTheSpellingOfTheLastProcessingArgument() {
        assertEquals(Optional.empty(), ProcessingArgument.lastOf(List.of("-parameters", "-processor", "a.B")));
        assertEquals(Optional.of(new ProcessingArgument("-proc:only")),
                ProcessingArgument.lastOf(List.of("-proc:none", "-proc:only")));
        assertEquals("-proc:NONE", ProcessingArgument.lastOf(List.of("-proc:NONE")).orElseThrow().toString());
        assertEquals("-proc:", ProcessingArgument.lastOf(List.of("-proc:")).orElseThrow().toString());
    }

    /** A mode is known by the very spelling of javac, and any other is left to it. */
    @Test
    void knowsAProcessingModeOnlyAsJavacSpellsIt() {
        assertEquals(Optional.of(ProcessingMode.ONLY), new ProcessingArgument("-proc:only").mode());
        assertEquals(Optional.of(ProcessingMode.NONE), new ProcessingArgument("-proc:none").mode());
        for (String unknown : List.of("-proc:NONE", "-proc:full", "-proc:")) {
            assertEquals(Optional.empty(), new ProcessingArgument(unknown).mode(), unknown);
        }
    }

    /** A list names its items between runs of commas, and {@code none} alone names no item. */
    @Test
    void readsTheItemsOfADebugList() {
        assertEquals(Optional.of(Set.of()), new DebugList("none").items());
        assertEquals(Optional.of(Set.of(DebugItem.LINES, DebugItem.SOURCE)), new DebugList("source,,lines,").items());
        assertEquals(Optional.of(Set.of()), new DebugList(",").items());
    }

    /** One word javac does not know is enough for it to reject the option. */
    @Test
    void knowsNoItemOfADebugListJavacRejects() {
        assertEquals(Optional.empty(), new DebugList("").items());
        assertEquals(Optional.empty(), new DebugList("SOURCE").items());
        assertEquals(Optional.empty(), new DebugList(",lines").items());
        assertEquals(Optional.empty(), new DebugList("lines,none").items());
    }

    /** Aliases name one charset; a name this JVM supports no charset for is the same only as itself. */
    @Test
    void comparesEncodingsByTheirCharset() {
        Optional<EncodingName> latin = Optional.of(new EncodingName("ISO-8859-1"));
        Optional<EncodingName> unknown = Optional.of(new EncodingName("x-unknown"));

        assertTrue(CompilerSettings.sameEncoding(latin, Optional.of(new EncodingName("latin1"))));
        assertFalse(CompilerSettings.sameEncoding(latin, Optional.of(new EncodingName("UTF-8"))));
        assertTrue(CompilerSettings.sameEncoding(unknown, unknown));
        assertFalse(CompilerSettings.sameEncoding(unknown, Optional.of(new EncodingName("X-Unknown"))));
        assertFalse(new EncodingName("not a name").supported());
    }

    /** A request that names no encoding is read in UTF-8, while a compilation that names none is read in no known one. */
    @Test
    void comparesAnEncodingThatIsNotNamed() {
        Optional<EncodingName> utf8 = Optional.of(new EncodingName("utf8"));

        assertTrue(CompilerSettings.sameEncoding(Optional.empty(), Optional.empty()));
        assertTrue(CompilerSettings.sameEncoding(Optional.empty(), utf8));
        assertFalse(CompilerSettings.sameEncoding(utf8, Optional.empty()));
    }
}
