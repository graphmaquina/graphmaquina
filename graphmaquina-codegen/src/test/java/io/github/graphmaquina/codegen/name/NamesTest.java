package io.github.graphmaquina.codegen.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class NamesTest {

    private static final List<Function<String, Record>> NAMES =
            List.of(TypeName::new, SpelledName::new, BinaryName::new, SimpleName::new, PackageName::new,
            ModuleName::new, MemberName::new, TypeParameterName::new, VariableName::new, CompilationId::new,
            RenderedType::new, FoldedName::new, RelativePath::new, SourcePath::new);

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

    /** The published lists hold a type and its nested ones, whose files sort the other way round than their names. */
    @Test
    void relativePathsFollowTheOrderOfTheirTexts() {
        RelativePath type = new BinaryName("fx.Docs").classFile();
        RelativePath nested = new BinaryName("fx.Docs$Definition").classFile();

        assertEquals(List.of(nested, type), List.of(type, nested).stream().sorted().toList());
        assertTrue(new RelativePath("fx/\uD840\uDC00").compareTo(new RelativePath("fx/\uFF21")) < 0);
    }

    @Test
    void aRelativePathGoesFromATypeToItsFilesAndBack() {
        TypeName type = new TypeName("pay.Orders");

        assertEquals(new RelativePath("pay/Orders.java"), type.sourceFile());
        assertEquals(type, type.sourceFile().type());
        assertEquals(new RelativePath("Orders.java"), new TypeName("Orders").sourceFile());
        assertEquals(new RelativePath("pay/Orders$Line.class"), new BinaryName("pay.Orders$Line").classFile());
        assertEquals(new RelativePath("Orders.java"), type.sourceFile().fileName());
        assertEquals(type.sourceFile(), RelativePath.of(new PackageName("pay"), Path.of("Orders.java")));
        assertEquals(new RelativePath("Orders.java"), RelativePath.of(PackageName.UNNAMED, Path.of("Orders.java")));
    }

    @Test
    void aRelativePathStaysUnderItsRootWhateverItStartsWith() {
        Path root = Path.of("out");

        assertEquals(root.resolve("pay").resolve("Orders.java"), new RelativePath("pay/Orders.java").under(root));
        assertEquals(root.resolve("etc").resolve("hosts"), new RelativePath("/etc//hosts").under(root));
        assertEquals(root, new RelativePath("").under(root));
    }

    @Test
    void aRelativePathTellsWhereItStands() {
        RelativePath path = new RelativePath("pay/Orders.java");

        assertTrue(path.isBeside(new RelativePath("pay/Refunds.java")));
        assertFalse(path.isBeside(new RelativePath("Pay/Refunds.java")));
        assertFalse(path.isBeside(new RelativePath("Orders.java")));
        assertTrue(path.isBelow(new PackageName("pay")));
        assertFalse(new RelativePath("payments/Orders.java").isBelow(new PackageName("pay")));
        assertEquals(path.folded(), new RelativePath("PAY/orders.JAVA").folded());
        assertNotEquals(path.folded(), new RelativePath("pay/Order.java").folded());
    }

    @Test
    void aFileIsOfAKindWhenItsNameHasMoreThanTheSuffix() {
        assertTrue(new RelativePath("fx/Docs.class").isA(FileKind.CLASS_FILE));
        assertFalse(new RelativePath("fx/.class").isA(FileKind.CLASS_FILE));
        assertFalse(new RelativePath("fx/Docs.java").isA(FileKind.CLASS_FILE));
        assertTrue(FileKind.JAVA_SOURCE.endsNameOf(Path.of("fx", ".java")));
        assertFalse(FileKind.JAVA_SOURCE.endsNameOf(Path.of("fx.java", "Docs.class")));
    }

    @Test
    void aSchemeIsReadInAnyCase() {
        assertTrue(UriScheme.JAR.isOf(URI.create("JAR:file:/a.jar!/b")));
        assertTrue(UriScheme.FILE.isOf(URI.create("file:/a")));
        assertFalse(UriScheme.FILE.isOf(URI.create("a/b")));
        assertFalse(UriScheme.FILE.isOf(URI.create("mem:/a")));
    }

    /** The generator and the processor compare what each renders of one type, so the text itself is fixed here. */
    @Test
    void aRenderedTypeWritesItsArgumentsItsWildcardsAndItsDimensions() {
        RenderedType order = RenderedType.of(new TypeName("pay.Order"));
        RenderedType map = RenderedType.of(Map.class).withArguments(List.of(order.asUpperBound(),
                order.asLowerBound(), RenderedType.WILDCARD));

        assertEquals("java.util.Map<? extends pay.Order, ? super pay.Order, ?>[]", map.array().toString());
        assertEquals("pay.Order<?>.Line", order.withArguments(List.of(RenderedType.WILDCARD))
                .member(new SimpleName("Line")).toString());
        assertEquals("long[]", RenderedType.of(long[].class).toString());
    }
}
