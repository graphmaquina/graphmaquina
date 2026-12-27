package io.github.graphmaquina.codegen.source;

import java.io.IOException;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AccessMode;
import java.nio.file.CopyOption;
import java.nio.file.DirectoryStream;
import java.nio.file.FileStore;
import java.nio.file.FileSystem;
import java.nio.file.LinkOption;
import java.nio.file.OpenOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.FileAttributeView;
import java.nio.file.attribute.UserPrincipalLookupService;
import java.nio.file.spi.FileSystemProvider;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;

/**
 * The files of the default file system, read through one that counts the channels opened on them and the ones closed
 * again, so a test can tell whether a jar was read and whether it is still held open, and that can fail to close one.
 * It answers what reading a jar asks; any other request throws {@code UnsupportedOperationException}.
 */
final class WatchedFileSystem extends FileSystem {

    private final FileSystemProvider provider = new Provider();
    private final Optional<IOException> closingFailure;
    private int opened;
    private int closed;

    /** A file system whose channels, once closed, throw {@code closingFailure} when there is one. */
    WatchedFileSystem(Optional<IOException> closingFailure) {
        this.closingFailure = closingFailure;
    }

    /** The path of this file system for {@code file}, a path of the default one. */
    Path watch(Path file) {
        return (Path) Proxy.newProxyInstance(Path.class.getClassLoader(), new Class<?>[] {Path.class},
                new Watched(this, file));
    }

    /** How many channels were opened on the files of this file system. */
    int opened() {
        return opened;
    }

    /** How many of them were closed. */
    int closed() {
        return closed;
    }

    /** The default file system's path behind {@code path}, or {@code path} itself when it is one. */
    private static Object real(Object path) {
        return path != null && Proxy.isProxyClass(path.getClass())
                && Proxy.getInvocationHandler(path) instanceof Watched watched ? watched.file() : path;
    }

    /** Calls {@code method} of {@code target}, throwing what it throws. */
    private static Object call(Object target, Method method, Object[] arguments) throws Throwable {
        try {
            return method.invoke(target, arguments);
        } catch (InvocationTargetException failure) {
            throw failure.getCause();
        }
    }

    /** A path that answers as {@code file} does, with paths of {@code files} in place of the default ones. */
    private record Watched(WatchedFileSystem files, Path file) implements InvocationHandler {

        @Override
        public Object invoke(Object proxy, Method method, Object[] arguments) throws Throwable {
            if (method.getReturnType() == FileSystem.class) {
                return files;
            }
            Object[] real = arguments == null ? new Object[0] : arguments.clone();
            for (int at = 0; at < real.length; at++) {
                real[at] = real(real[at]);
            }
            Object answer = call(file, method, real);
            return answer instanceof Path path ? files.watch(path) : answer;
        }
    }

    /** A channel that answers as {@code channel} does and is counted when it is closed for the first time. */
    @RequiredArgsConstructor
    private final class CountedChannel implements SeekableByteChannel {

        private final SeekableByteChannel channel;

        @Override
        public int read(ByteBuffer target) throws IOException { return channel.read(target); }

        @Override
        public int write(ByteBuffer source) throws IOException { return channel.write(source); }

        @Override
        public long position() throws IOException { return channel.position(); }

        @Override
        public SeekableByteChannel position(long position) throws IOException {
            channel.position(position);
            return this;
        }

        @Override
        public long size() throws IOException { return channel.size(); }

        @Override
        public SeekableByteChannel truncate(long size) throws IOException {
            channel.truncate(size);
            return this;
        }

        @Override
        public boolean isOpen() { return channel.isOpen(); }

        @Override
        public void close() throws IOException {
            boolean closing = channel.isOpen();
            channel.close();
            if (closing) {
                closed++;
                if (closingFailure.isPresent()) {
                    throw closingFailure.get();
                }
            }
        }
    }

    @Override
    public FileSystemProvider provider() {
        return provider;
    }

    @Override
    public void close() {
        throw new UnsupportedOperationException("close");
    }

    @Override
    public boolean isOpen() {
        return true;
    }

    @Override
    public boolean isReadOnly() {
        return true;
    }

    @Override
    public String getSeparator() {
        return Path.of("").getFileSystem().getSeparator();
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
        return watch(Path.of(first, more));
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

    /** Asks the default provider what reading a file needs, and counts the channels. */
    private final class Provider extends FileSystemProvider {

        private static Path file(Path path) {
            return (Path) real(path);
        }

        private static FileSystemProvider defaults(Path path) {
            return file(path).getFileSystem().provider();
        }

        @Override
        public String getScheme() {
            return "watched";
        }

        @Override
        public SeekableByteChannel newByteChannel(Path path, Set<? extends OpenOption> options,
                FileAttribute<?>... attributes) throws IOException {
            opened++;
            return new CountedChannel(defaults(path).newByteChannel(file(path), options, attributes));
        }

        @Override
        public void checkAccess(Path path, AccessMode... modes) throws IOException {
            defaults(path).checkAccess(file(path), modes);
        }

        @Override
        public <A extends BasicFileAttributes> A readAttributes(Path path, Class<A> type, LinkOption... options)
                throws IOException {
            return defaults(path).readAttributes(file(path), type, options);
        }

        @Override
        public Map<String, Object> readAttributes(Path path, String attributes, LinkOption... options)
                throws IOException {
            return defaults(path).readAttributes(file(path), attributes, options);
        }

        @Override
        public <V extends FileAttributeView> V getFileAttributeView(Path path, Class<V> type, LinkOption... options) {
            return defaults(path).getFileAttributeView(file(path), type, options);
        }

        @Override
        public boolean isSameFile(Path path, Path other) throws IOException {
            return defaults(path).isSameFile(file(path), file(other));
        }

        @Override
        public boolean isHidden(Path path) throws IOException {
            return defaults(path).isHidden(file(path));
        }

        @Override
        public FileStore getFileStore(Path path) throws IOException {
            return defaults(path).getFileStore(file(path));
        }

        @Override
        public DirectoryStream<Path> newDirectoryStream(Path directory, DirectoryStream.Filter<? super Path> filter) {
            throw new UnsupportedOperationException("newDirectoryStream");
        }

        @Override
        public FileSystem newFileSystem(URI uri, Map<String, ?> environment) {
            throw new UnsupportedOperationException("newFileSystem");
        }

        @Override
        public FileSystem getFileSystem(URI uri) {
            throw new UnsupportedOperationException("getFileSystem");
        }

        @Override
        public Path getPath(URI uri) {
            throw new UnsupportedOperationException("getPath");
        }

        @Override
        public void createDirectory(Path directory, FileAttribute<?>... attributes) {
            throw new UnsupportedOperationException("createDirectory");
        }

        @Override
        public void delete(Path path) {
            throw new UnsupportedOperationException("delete");
        }

        @Override
        public void copy(Path source, Path target, CopyOption... options) {
            throw new UnsupportedOperationException("copy");
        }

        @Override
        public void move(Path source, Path target, CopyOption... options) {
            throw new UnsupportedOperationException("move");
        }

        @Override
        public void setAttribute(Path path, String attribute, Object value, LinkOption... options) {
            throw new UnsupportedOperationException("setAttribute");
        }
    }
}
