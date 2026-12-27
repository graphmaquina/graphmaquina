package io.github.graphmaquina.codegen.source;

import java.net.URI;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;

/**
 * A path that renders as {@code text}, is already absolute and normal, and belongs to {@code files}. No other question
 * is ever asked of it, so any other throws {@code UnsupportedOperationException}.
 */
record BackslashPath(String text, FileSystem files) implements Path {

    private static UnsupportedOperationException neverAsked() {
        return new UnsupportedOperationException("nothing asks this of the path");
    }

    @Override
    public FileSystem getFileSystem() { return files; }

    @Override
    public Path toAbsolutePath() { return this; }

    @Override
    public Path normalize() { return this; }

    @Override
    public boolean isAbsolute() { throw neverAsked(); }

    @Override
    public Path getRoot() { throw neverAsked(); }

    @Override
    public Path getFileName() { throw neverAsked(); }

    @Override
    public Path getParent() { throw neverAsked(); }

    @Override
    public int getNameCount() { throw neverAsked(); }

    @Override
    public Path getName(int index) { throw neverAsked(); }

    @Override
    public Path subpath(int beginIndex, int endIndex) { throw neverAsked(); }

    @Override
    public boolean startsWith(Path other) { throw neverAsked(); }

    @Override
    public boolean endsWith(Path other) { throw neverAsked(); }

    @Override
    public Path resolve(Path other) { throw neverAsked(); }

    @Override
    public Path relativize(Path other) { throw neverAsked(); }

    @Override
    public URI toUri() { throw neverAsked(); }

    @Override
    public Path toRealPath(LinkOption... options) { throw neverAsked(); }

    @Override
    public WatchKey register(WatchService watcher, WatchEvent.Kind<?>[] events, WatchEvent.Modifier... modifiers) {
        throw neverAsked();
    }

    @Override
    public int compareTo(Path other) { throw neverAsked(); }

    @Override
    public String toString() { return text; }
}
