package io.github.graphmaquina.codegen.source;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.graphmaquina.codegen.name.MemberName;
import org.junit.jupiter.api.Test;

/** Verifies the JavaBeans decapitalization a marked getter's logical property name is derived with. */
class PropertyNamesTest {

    private static final MemberName STATUS = new MemberName("status");

    @Test
    void getterNamesPreserveJavaBeansAcronyms() {
        assertEquals(STATUS, PropertyNames.fromGetter(new MemberName("getStatus")));
        assertEquals(new MemberName("ready"), PropertyNames.fromGetter(new MemberName("isReady")));
        assertEquals(new MemberName("URL"), PropertyNames.fromGetter(new MemberName("getURL")));
        assertEquals(STATUS, PropertyNames.fromGetter(STATUS));
    }

    @Test
    void aGetterOfOneLetterNamesAPropertyOfOneLetter() {
        assertEquals(new MemberName("x"), PropertyNames.fromGetter(new MemberName("getX")));
        assertEquals(new MemberName("y"), PropertyNames.fromGetter(new MemberName("isY")));
    }

    @Test
    void prefixesThatAreNotFollowedByAnUpperCaseLetterAreKept() {
        assertEquals(new MemberName("getter"), PropertyNames.fromGetter(new MemberName("getter")));
        assertEquals(new MemberName("island"), PropertyNames.fromGetter(new MemberName("island")));
        assertEquals(new MemberName("get"), PropertyNames.fromGetter(new MemberName("get")));
        assertEquals(new MemberName("is"), PropertyNames.fromGetter(new MemberName("is")));
    }
}
