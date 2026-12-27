package io.github.graphmaquina.codegen.name;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.Unnamed;
import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class NamesTest {

    private static final PackageName PAY = new PackageName("pay");
    private static final SimpleName ORDERS = new SimpleName("Orders");
    private static final SimpleName LINE = new SimpleName("Line");
    private static final TypeName PAY_ORDERS = new TypeName("pay.Orders");
    private static final TypeName PAY_ORDERS_LINE = new TypeName("pay.Orders.Line");
    private static final RelativePath ORDERS_SOURCE = new RelativePath("Orders.java");
    private static final RelativePath PAY_ORDERS_SOURCE = new RelativePath("pay/Orders.java");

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
        String text = ORDERS.value();
        for (Function<String, Record> first : NAMES) {
            for (Function<String, Record> second : NAMES) {
                if (first == second) {
                    assertEquals(first.apply(text), second.apply(text));
                } else {
                    assertNotEquals(first.apply(text), second.apply(text));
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
        assertEquals(new TypeName("java.util.Map.Entry"), TypeName.of(Map.Entry.class));
        assertEquals(PAY_ORDERS_LINE, TypeName.of(PAY_ORDERS_LINE.segments()));
        assertEquals(new SimpleName("pay"), PAY_ORDERS_LINE.firstSegment());
        assertEquals(LINE, PAY_ORDERS_LINE.simpleName());
        assertEquals(PAY_ORDERS, PAY_ORDERS_LINE.declaringType());
        assertEquals(PAY_ORDERS_LINE, PAY_ORDERS_LINE.declaringType().member(LINE));
        assertEquals(PAY, PAY_ORDERS_LINE.declaringType().topLevelPackage());
        assertEquals(new BinaryName("pay.Orders"), PAY_ORDERS_LINE.declaringType().topLevelBinaryName());
    }

    @Test
    void aTopLevelTypeOfTheUnnamedPackageIsItsOwnFirstSegment() {
        assertEquals(ORDERS, Unnamed.ORDERS.firstSegment());
        assertEquals(ORDERS, Unnamed.ORDERS.simpleName());
        assertEquals(PackageName.UNNAMED, Unnamed.ORDERS.topLevelPackage());
    }

    @Test
    void aTypeIsNamedWithinItsOwnPackageOnly() {
        assertEquals(new SpelledName("Orders.Line"), PAY_ORDERS_LINE.within(PAY));
        assertEquals(new SpelledName("pay.Orders.Line"), PAY_ORDERS_LINE.within(PackageName.UNNAMED));
        IllegalArgumentException refused =
                assertThrows(IllegalArgumentException.class, () -> PAY_ORDERS_LINE.within(new PackageName("pa")));
        assertEquals("pay.Orders.Line is not declared in package pa", refused.getMessage());
    }

    @Test
    void aPackageQualifiesItsTypesUnlessItIsUnnamed() {
        PackageName pay = new PackageName("pay.core");

        assertEquals(new TypeName("pay.core.Orders"), pay.type(ORDERS));
        assertEquals(new TypeName("Orders"), PackageName.UNNAMED.type(ORDERS));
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

        assertEquals(List.of(ORDERS, LINE), line.segments());
        assertEquals(ORDERS, line.firstSegment());
        assertEquals(LINE, line.simpleName());
        assertEquals(new TypeName("Orders.Line"), line.canonical());
        assertEquals(Optional.of(new SpelledName("Orders")), line.qualifier());
        assertEquals(Optional.empty(), new SpelledName("Line").qualifier());
        assertEquals(line, new SpelledName("Orders").select(LINE));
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
        assertEquals(new RenderedType("pay.Orders[]"), RenderedType.of(PAY_ORDERS).array());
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
        RelativePath type = Fx.DOCS.topLevelBinaryName().classFile();
        RelativePath nested = new BinaryName("fx.Docs$Definition").classFile();

        assertEquals(List.of(nested, type), List.of(type, nested).stream().sorted().toList());
        assertTrue(new RelativePath("fx/\uD840\uDC00").compareTo(new RelativePath("fx/\uFF21")) < 0);
    }

    @Test
    void aRelativePathGoesFromATypeToItsFilesAndBack() {
        assertEquals(PAY_ORDERS_SOURCE, PAY_ORDERS.sourceFile());
        assertEquals(PAY_ORDERS, PAY_ORDERS.sourceFile().type());
        assertEquals(ORDERS_SOURCE, new TypeName("Orders").sourceFile());
        assertEquals(new RelativePath("pay/Orders$Line.class"), new BinaryName("pay.Orders$Line").classFile());
        assertEquals(ORDERS_SOURCE, PAY_ORDERS.sourceFile().fileName());
        assertEquals(PAY_ORDERS.sourceFile(), RelativePath.of(PAY, Path.of("Orders.java")));
        assertEquals(ORDERS_SOURCE, RelativePath.of(PackageName.UNNAMED, Path.of("Orders.java")));
    }

    @Test
    void aRelativePathStaysUnderItsRootWhateverItStartsWith() {
        Path root = Path.of("out");

        assertEquals(root.resolve("pay").resolve("Orders.java"), PAY_ORDERS_SOURCE.under(root));
        assertEquals(root.resolve("etc").resolve("hosts"), new RelativePath("/etc//hosts").under(root));
        assertEquals(root, new RelativePath("").under(root));
    }

    @Test
    void aRelativePathTellsWhereItStands() {
        assertTrue(PAY_ORDERS_SOURCE.isBeside(new RelativePath("pay/Refunds.java")));
        assertFalse(PAY_ORDERS_SOURCE.isBeside(new RelativePath("Pay/Refunds.java")));
        assertFalse(PAY_ORDERS_SOURCE.isBeside(ORDERS_SOURCE));
        assertTrue(PAY_ORDERS_SOURCE.isBelow(PAY));
        assertFalse(new RelativePath("payments/Orders.java").isBelow(PAY));
        assertEquals(PAY_ORDERS_SOURCE.folded(), new RelativePath("PAY/orders.JAVA").folded());
        assertNotEquals(PAY_ORDERS_SOURCE.folded(), new RelativePath("pay/Order.java").folded());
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
                .member(LINE).toString());
        assertEquals("long[]", RenderedType.of(long[].class).toString());
    }
}
