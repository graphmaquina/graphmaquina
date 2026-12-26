package io.github.graphmaquina.codegen.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class NamesTest {

    private static final List<Function<String, Record>> NAMES = List.of(TypeName::new, SpelledName::new,
            BinaryName::new, SimpleName::new, PackageName::new, ModuleName::new, MemberName::new,
            TypeParameterName::new, VariableName::new, CompilationId::new, RenderedType::new, FoldedName::new);

    @Test
    void everyNamePrintsItsTextAlone() {
        for (Function<String, Record> name : NAMES) {
            assertEquals("pay.Orders", name.apply("pay.Orders").toString());
        }
    }

    @Test
    void aNameNeverEqualsOneOfAnotherKindWithTheSameText() {
        for (Function<String, Record> first : NAMES) {
            for (Function<String, Record> second : NAMES) {
                if (first == second) {
                    assertEquals(first.apply("Orders"), second.apply("Orders"));
                } else {
                    assertNotEquals(first.apply("Orders"), second.apply("Orders"));
                }
            }
        }
    }

    @Test
    void aNameTakesAnyTextButNull() {
        for (Function<String, Record> name : NAMES) {
            assertEquals("", name.apply("").toString());
            assertEquals(" no name \0", name.apply(" no name \0").toString());
            assertThrows(NullPointerException.class, () -> name.apply(null));
        }
    }

    @Test
    void typeNamesFollowTheOrderOfTheirTexts() {
        List<TypeName> sorted = List.of(new TypeName("a$B"), new TypeName("a.B"), new TypeName("aB"),
                new TypeName("b.A"));

        assertEquals(sorted, sorted.reversed().stream().sorted().toList());
    }

    @Test
    void aTypeNameTellsItsPartsApart() {
        TypeName line = new TypeName("pay.Orders.Line");

        assertEquals(new TypeName("java.util.Map.Entry"), TypeName.of(Map.Entry.class));
        assertEquals(line, TypeName.of(line.segments()));
        assertEquals(new SimpleName("pay"), line.firstSegment());
        assertEquals(new SimpleName("Line"), line.simpleName());
        assertEquals(new TypeName("pay.Orders"), line.declaringType());
        assertEquals(line, line.declaringType().member(new SimpleName("Line")));
        assertEquals(new PackageName("pay"), line.declaringType().topLevelPackage());
        assertEquals(new BinaryName("pay.Orders"), line.declaringType().topLevelBinaryName());
    }

    @Test
    void aTopLevelTypeOfTheUnnamedPackageIsItsOwnFirstSegment() {
        TypeName orders = new TypeName("Orders");

        assertEquals(new SimpleName("Orders"), orders.firstSegment());
        assertEquals(new SimpleName("Orders"), orders.simpleName());
        assertEquals(PackageName.UNNAMED, orders.topLevelPackage());
    }

    @Test
    void aTypeIsNamedWithinItsOwnPackageOnly() {
        TypeName line = new TypeName("pay.Orders.Line");

        assertEquals(new SpelledName("Orders.Line"), line.within(new PackageName("pay")));
        assertEquals(new SpelledName("pay.Orders.Line"), line.within(PackageName.UNNAMED));
        IllegalArgumentException refused =
                assertThrows(IllegalArgumentException.class, () -> line.within(new PackageName("pa")));
        assertEquals("pay.Orders.Line is not declared in package pa", refused.getMessage());
    }

    @Test
    void aPackageQualifiesItsTypesUnlessItIsUnnamed() {
        PackageName pay = new PackageName("pay.core");

        assertEquals(new TypeName("pay.core.Orders"), pay.type(new SimpleName("Orders")));
        assertEquals(new TypeName("Orders"), PackageName.UNNAMED.type(new SimpleName("Orders")));
        assertFalse(pay.isUnnamed());
        assertTrue(PackageName.UNNAMED.isUnnamed());
        assertTrue(PackageName.of(List.of()).isUnnamed());
        assertEquals(List.of(), PackageName.UNNAMED.segments());
        assertEquals(List.of(new SimpleName("pay"), new SimpleName("core")), pay.segments());
        assertEquals("package pay.core", pay.describe());
        assertEquals("the unnamed package", PackageName.UNNAMED.describe());
        assertEquals(new PackageName("java.lang"), PackageName.JAVA_LANG);
    }

    @Test
    void aSpelledNameSelectsFromItsQualifier() {
        SpelledName line = new SpelledName("Orders.Line");

        assertEquals(List.of(new SimpleName("Orders"), new SimpleName("Line")), line.segments());
        assertEquals(new SimpleName("Orders"), line.firstSegment());
        assertEquals(new SimpleName("Line"), line.simpleName());
        assertEquals(new TypeName("Orders.Line"), line.canonical());
        assertEquals(Optional.of(new SpelledName("Orders")), line.qualifier());
        assertEquals(Optional.empty(), new SpelledName("Line").qualifier());
        assertEquals(line, new SpelledName("Orders").select(new SimpleName("Line")));
        assertEquals(line, SpelledName.of(new TypeName("Orders.Line")));
    }

    @Test
    void everyDotSeparatesASegmentEvenAnEmptyOne() {
        assertEquals(List.of(new SimpleName("a"), new SimpleName(""), new SimpleName("")),
                new SpelledName("a..").segments());
        assertEquals(List.of(new SimpleName("")), new TypeName("").segments());
    }

    @Test
    void aBinaryNameSeparatesAMemberTypeWithADollar() {
        assertEquals(new BinaryName("java.util.Map$Entry"), BinaryName.of(Map.Entry.class));
    }

    @Test
    void aRenderedTypeIsTheUseASourceWrites() {
        assertEquals(new RenderedType("java.util.Map.Entry"), RenderedType.of(Map.Entry.class));
        assertEquals(new RenderedType("boolean"), RenderedType.of(boolean.class));
        assertEquals(new RenderedType("pay.Orders[]"), RenderedType.of(new TypeName("pay.Orders")).array());
    }

    @Test
    void aFoldedNameIsTheSameForEveryCase() {
        assertEquals(FoldedName.of("pay/ORDERS.java"), FoldedName.of("PAY/orders.JAVA"));
        assertEquals(FoldedName.of("\u0130"), FoldedName.of("i"));
        assertNotEquals(FoldedName.of("pay"), FoldedName.of("pays"));
    }

    @Test
    void aMemberNameReadsAConstantInCamelCase() {
        assertEquals(new MemberName("unnamedModule"), MemberName.of(Sample.UNNAMED_MODULE));
    }

    private enum Sample { UNNAMED_MODULE }
}
