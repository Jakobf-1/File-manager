package ftpmanager;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/**
 * Protocol independent view of a remote server. Paths are absolute remote
 * paths (e.g. "/pub/files"). Implementations may keep a persistent
 * connection (SFTP/SMB) or reconnect per operation (FTP/FTPS). Only one
 * operation runs at a time, so persistent implementations use plain
 * synchronization.
 */
public interface Remote {

    /** Returns the absolute path of the current working directory. */
    String pwd() throws IOException;

    /** Lists the given absolute directory path. */
    List<RemoteEntry> list(String path) throws IOException;

    void makeDirectory(String path) throws IOException;

    /** Deletes a file or (empty) directory. */
    void delete(String path, boolean isDir) throws IOException;

    void rename(String from, String to) throws IOException;

    void upload(Path local, String remotePath, ProgressListener progress) throws IOException;

    void download(String remotePath, Path local, ProgressListener progress) throws IOException;

    /** Releases any persistent resources. */
    void close() throws IOException;
}
