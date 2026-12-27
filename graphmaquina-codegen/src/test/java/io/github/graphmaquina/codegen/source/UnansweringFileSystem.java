package io.github.graphmaquina.codegen.source;

import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Set;

/**
 * A file system that answers nothing but its separator, which the one that extends it gives with whatever else its test
 * asks: any other request throws {@code UnsupportedOperationException} with the name of the method.
 */
abstract class UnansweringFileSystem extends FileSystem {

    @Override
    public FileSystemProvider provider() {
        throw new UnsupportedOperationException("provider");
    }

    @Override
    public void close() {
        throw new UnsupportedOperationException("close");
    }

    @Override
    public boolean isOpen() {
        throw new UnsupportedOperationException("isOpen");
    }

    @Override
    public boolean isReadOnly() {
        throw new UnsupportedOperationException("isReadOnly");
    }

    @Override
    public Iterable<Path> getRootDirectories() {
        throw new UnsupportedOperationException("getRootDirectories");
    }

    @Override
    public Iterable<FileStore> getFileStores() {
        throw new UnsupportedOperationException("getFileStores");
    }

    @Override
    public Set<String> supportedFileAttributeViews() {
        throw new UnsupportedOperationException("supportedFileAttributeViews");
    }

    @Override
    public Path getPath(String first, String... more) {
        throw new UnsupportedOperationException("getPath");
    }

    @Override
    public PathMatcher getPathMatcher(String syntaxAndPattern) {
        throw new UnsupportedOperationException("getPathMatcher");
    }

    @Override
    public UserPrincipalLookupService getUserPrincipalLookupService() {
        throw new UnsupportedOperationException("getUserPrincipalLookupService");
    }

    @Override
    public WatchService newWatchService() {
        throw new UnsupportedOperationException("newWatchService");
    }
}
