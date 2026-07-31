package ftpmanager;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.apache.commons.net.ftp.FTPFile;

/**
 * FTP/FTPS implementation of {@link Remote}. Reconnects for every
 * operation (like the original design), which keeps the code simple and
 * thread safe at the cost of a small handshake per operation.
 */
public final class FtpRemote implements Remote {

    private final FtpSession session;

    public FtpRemote(String host, int port, String user, String pass, boolean useTls, boolean passive) {
        this.session = new FtpSession(host, port, user, pass, useTls, passive);
    }

    private static RemoteEntry adapt(FTPFile f) {
        long size = f.isDirectory() ? -1 : f.getSize();
        Date modified = f.getTimestamp() == null ? null : f.getTimestamp().getTime();
        return new RemoteEntry(f.getName(), f.isDirectory(), size, modified);
    }

    @Override
    public String pwd() throws IOException {
        return FtpSession.pwd(session);
    }

    @Override
    public List<RemoteEntry> list(String path) throws IOException {
        List<RemoteEntry> out = new ArrayList<>();
        for (FTPFile f : FtpSession.list(session, path)) {
            if (!".".equals(f.getName()) && !"..".equals(f.getName())) {
                out.add(adapt(f));
            }
        }
        return out;
    }

    @Override
    public void makeDirectory(String path) throws IOException {
        FtpSession.makeDirectory(session, path);
    }

    @Override
    public void delete(String path, boolean isDir) throws IOException {
        FtpSession.delete(session, path, isDir);
    }

    @Override
    public void rename(String from, String to) throws IOException {
        FtpSession.rename(session, from, to);
    }

    @Override
    public void upload(Path local, String remotePath, ProgressListener progress) throws IOException {
        FtpSession.upload(session, local, remotePath, progress);
    }

    @Override
    public void download(String remotePath, Path local, ProgressListener progress) throws IOException {
        FtpSession.download(session, remotePath, local, progress);
    }

    @Override
    public void close() {
        // fresh connection per operation; nothing to release
    }
}
