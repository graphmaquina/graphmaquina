package io.github.graphmaquina.maven;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins what {@link JavacArguments} makes of the arguments of a compiler execution, and how the values of {@code -proc:}
 * and {@code -g:} are read: a value javac alone can judge is answered as unknown, never refused here.
 */
class JavacArgumentsTest {

    @Test
    void theLastOccurrenceOfAnOptionGivesItsValueUnderAnyOfItsNames() {
        assertEquals(Optional.of(new Setting("the compiler argument --processor-path=two.jar",
                new SettingValue("two.jar"))), arguments("-processorpath", "one.jar", "--processor-path=two.jar", "-g")
                .last(JavacOption.PROCESSOR_PATH));
        // The argument after an occurrence is its value, and no occurrence of its own, whatever it looks like.
        assertEquals(Optional.of(new Setting("the compiler argument -processorpath --processor-path",
                new SettingValue("--processor-path"))),
                arguments("-processorpath", "--processor-path", "one.jar").last(JavacOption.PROCESSOR_PATH));
        assertEquals(Optional.of(new Setting("the compiler argument --release ", new SettingValue(""))),
                arguments("--release", "21", "--release").last(JavacOption.RELEASE));
        assertEquals(Optional.empty(), arguments("-Xlint:all", "21").last(JavacOption.RELEASE));
    }

    @Test
    void anOptionSpelledWithOneDashTakesNoValueAfterAnEqualsSign() {
        JavacArguments arguments = arguments("-encoding=UTF-16", "-processorpath=one.jar");

        assertEquals(Optional.empty(), arguments.last(JavacOption.ENCODING));
        assertEquals(Optional.empty(), arguments.last(JavacOption.PROCESSOR_PATH));
    }

    /**
     * The list of the processors is looked up from the end: a last {@code -processor} without a value gives none, and an
     * earlier one is not read in its place.
     */
    @Test
    void theArgumentAfterTheLastOccurrenceIsTheOneThatFollowsIt() {
        assertEquals(Optional.of(new JavacArgument("p.Two")),
                arguments("-processor", "p.One", "-processor", "p.Two").afterLast(JavacOption.PROCESSOR));
        assertEquals(Optional.empty(), arguments("-processor", "p.One", "-processor").afterLast(JavacOption.PROCESSOR));
        assertEquals(Optional.empty(), arguments("p.One").afterLast(JavacOption.PROCESSOR));
    }

    @Test
    void everyJoinedOptionIsAnsweredInItsOrder() {
        assertEquals(List.of(new Setting("the compiler argument -g:lines", new SettingValue("lines")),
                new Setting("the compiler argument -g:", new SettingValue(""))),
                arguments("-g", "-g:lines", "-proc:none", "-g:").all(JoinedJavacOption.DEBUG));
    }

    @Test
    void aProcessingModeIsReadInCapitalsOrNotAndAnyOtherValueIsLeftToJavac() {
        assertEquals(Optional.of(ProcessingMode.NONE), ProcessingMode.of(new SettingValue("none")));
        assertEquals(Optional.of(ProcessingMode.ONLY), ProcessingMode.of(new SettingValue("ONLY")));
        assertEquals(Optional.of(ProcessingMode.FULL), ProcessingMode.of(new SettingValue("Full")));
        for (String unknown : List.of("", " none", "nothing", "${mode}")) {
            assertEquals(Optional.empty(), ProcessingMode.of(new SettingValue(unknown)), unknown);
        }
    }

    @Test
    void theItemsOfADebugListAreReadAsJavacSpellsThemAndAnyOtherListIsLeftToJavac() {
        Map<String, Set<DebugItem>> readable = Map.of(
                "none", EnumSet.noneOf(DebugItem.class),
                ",", EnumSet.noneOf(DebugItem.class),
                "source", EnumSet.of(DebugItem.SOURCE),
                "lines,vars", EnumSet.of(DebugItem.LINES, DebugItem.VARS),
                "lines,,source,", EnumSet.of(DebugItem.LINES, DebugItem.SOURCE));
        readable.forEach((String list, Set<DebugItem> items) ->
                assertEquals(Optional.of(items), DebugItem.listedIn(new SettingValue(list)), list));

        for (String unreadable : List.of("", "Source", "None", "none,source", ",lines", "lines, vars", "all")) {
            assertEquals(Optional.empty(), DebugItem.listedIn(new SettingValue(unreadable)), unreadable);
        }
    }

    private static JavacArguments arguments(String... spellings) {
        return new JavacArguments(Stream.of(spellings).map(JavacArgument::new).toList());
    }
}
