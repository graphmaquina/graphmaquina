package io.github.graphmaquina.codegen.manifest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.graphmaquina.annotation.internal.SymbolKind;
import io.github.graphmaquina.codegen.fixture.Folder;
import io.github.graphmaquina.codegen.fixture.Fx;
import io.github.graphmaquina.codegen.fixture.OtherPackages;
import io.github.graphmaquina.codegen.fixture.OutputFile;
import io.github.graphmaquina.codegen.model.GenerationModel;
import io.github.graphmaquina.codegen.model.SourceLocation;
import io.github.graphmaquina.codegen.model.SymbolDescriptor;
import io.github.graphmaquina.codegen.name.BinaryName;
import io.github.graphmaquina.codegen.name.CompilationId;
import io.github.graphmaquina.codegen.name.MemberName;
import io.github.graphmaquina.codegen.name.SimpleName;
import io.github.graphmaquina.codegen.name.SourcePath;
import io.github.graphmaquina.codegen.name.TypeName;
import io.github.graphmaquina.codegen.source.ProducerJars;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.StandardLocation;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies that the classpath entry of a class file is found from the URI javac gives it, for a jar and for a
 * directory of classes kept under a path that is not plain ASCII, as a home directory with an accented name is, and
 * that a type is reported as missing from the index of its entry only when that index does not list it.
 */
class PublishedEntriesTest {

    /** The one class both entries carry. */
    private static final BinaryName PAYMENTS = OtherPackages.PAYMENTS.topLevelBinaryName();
    private static final TypeName PAYMENT_ACTIONS_REFS = new TypeName("pay.PaymentActionsRefs");
    private static final SimpleName REFUND = new SimpleName("Refund");

    /** The class file of {@link #PAYMENTS}, and what stands in it: javac never reads it here. */
    private static final String CLASS_FILE = "pay/Payments.class";
    private static final String NO_CLASS = "not a class";

    @TempDir
    Path directory;

    @Test
    void findsTheJarOfAClassFileUnderAPathThatIsNotAscii() throws IOException {
        Path jar = Files.createDirectories(directory.resolve("producer ñ")).resolve("producer.jar");
        try (OutputStream target = Files.newOutputStream(jar);
                JarOutputStream out = new JarOutputStream(target)) {
            out.putNextEntry(new JarEntry(CLASS_FILE));
            out.write(NO_CLASS.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }

        assertEquals(Optional.of(jar.toAbsolutePath().normalize()),
                PublishedEntries.entry(uriOf(jar), PAYMENTS));
    }

    @Test
    void findsTheDirectoryOfAClassFileUnderAPathThatIsNotAscii() throws IOException {
        Path classes = directory.resolve("producer ñ/classes");
        Files.createDirectories(classes.resolve(CLASS_FILE).getParent());
        Files.writeString(classes.resolve(CLASS_FILE), NO_CLASS, StandardCharsets.UTF_8);

        assertEquals(Optional.of(classes.toAbsolutePath().normalize()),
                PublishedEntries.entry(uriOf(classes), PAYMENTS));
    }

    @Test
    void reportsASymbolOnlyWhenTheIndexOfItsEntryDoesNotListIt() throws IOException {
        Path classes = ProducerJars.published(Folder.CLASSES.in(directory), OutputFile.PUBLISHED_INDEX,
                new ExportIndex(2, Fx.TOOL, new CompilationId("pay:actions:main"),
                new GenerationModel(List.of(), List.of(symbol(new SimpleName("Capture")), symbol(REFUND))), List.of()));

        assertEquals(Optional.empty(), PublishedEntries.unlistedReason(classes,
                PAYMENT_ACTIONS_REFS.member(REFUND)));
        assertEquals(Optional.of(" comes from " + classes + ", whose export index META-INF/graphmaquina/exports.json"
                + " does not list it, so that index is stale or another build's: package the index"
                + " the producer's StateGraph build publishes with its classes, or rebuild the producer through the"
                + " complete lifecycle"),
                PublishedEntries.unlistedReason(classes, PAYMENT_ACTIONS_REFS.member(new SimpleName("Cancel"))));
    }

    /** The class output of a compilation is one of the entries of its classpath, however that entry is spelled. */
    @Test
    void tellsAnEntryFromTheClassOutputByTheFileItLocates() throws IOException {
        Path output = Files.createDirectory(Folder.CLASSES.in(directory));
        Path dependency = Files.createDirectory(directory.resolve("dependency"));

        assertTrue(PublishedEntries.sameFile(dependency.resolve("../classes"), output));
        assertFalse(PublishedEntries.sameFile(dependency, output));
    }

    /** An action of {@code pay.PaymentActions} exported as {@code name}. */
    private static SymbolDescriptor symbol(SimpleName name) {
        return new SymbolDescriptor(PAYMENT_ACTIONS_REFS.member(name), new TypeName("pay.PaymentActions"),
                new MemberName(name.value().toLowerCase()), Set.of(SymbolKind.ACTION), List.of(), Optional.empty(),
                new SourceLocation(new SourcePath("src/pay/PaymentActions.java"), 1, 1));
    }

    /** The URI javac's own file manager gives {@code pay.Payments} on a classpath of {@code entry} alone. */
    private static URI uriOf(Path entry) throws IOException {
        try (StandardJavaFileManager files =
                ToolProvider.getSystemJavaCompiler().getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            files.setLocationFromPaths(StandardLocation.CLASS_PATH, List.of(entry));
            JavaFileObject read = files.getJavaFileForInput(StandardLocation.CLASS_PATH, PAYMENTS.value(),
                    JavaFileObject.Kind.CLASS);
            return read.toUri();
        }
    }
}
