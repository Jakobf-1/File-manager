package ftpmanager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.hierynomus.msdtyp.AccessMask;
import com.hierynomus.msfscc.FileAttributes;
import com.hierynomus.msfscc.fileinformation.FileIdBothDirectoryInformation;
import com.hierynomus.msfscc.fileinformation.FileRenameInformation;
import com.hierynomus.mssmb2.SMB2CreateDisposition;
import com.hierynomus.mssmb2.SMB2CreateOptions;
import com.hierynomus.mssmb2.SMB2ShareAccess;
import com.hierynomus.smbj.SMBClient;
import com.hierynomus.smbj.auth.AuthenticationContext;
import com.hierynomus.smbj.connection.Connection;
import com.hierynomus.smbj.session.Session;
import com.hierynomus.smbj.share.DiskShare;
import com.hierynomus.smbj.share.File;

/**
 * SMB (Windows share) implementation of {@link Remote}. Remote paths are
 * written as "/share/path"; the first path segment is the share name and
 * the share is connected lazily and cached. Only one operation runs at a
 * time so operations are synchronized on this instance.
 */
public final class SmbRemote implements Remote {

    private static final long FILE_ATTR_DIRECTORY = FileAttributes.FILE_ATTRIBUTE_DIRECTORY.getValue();

    private final SMBClient client;
    private final Connection connection;
    private final Session session;
    private final Map<String, DiskShare> shares = new HashMap<>();

    private SmbRemote(SMBClient client, Connection connection, Session session) {
        this.client = client;
        this.connection = connection;
        this.session = session;
    }

    public static SmbRemote open(String host, int port, String user, String pass) throws IOException {
        SMBClient c = new SMBClient();
        Connection conn;
        try {
            conn = c.connect(host, port <= 0 ? 445 : port);
        } catch (IOException e) {
            c.close();
            throw new IOException("SMB connection failed: " + e.getMessage(), e);
        }
        try {
            AuthenticationContext auth;
            if (user == null || user.isEmpty()) {
                auth = AuthenticationContext.anonymous();
            } else {
                auth = new AuthenticationContext(user, pass == null ? new char[0] : pass.toCharArray(), null);
            }
            Session s = conn.authenticate(auth);
            return new SmbRemote(c, conn, s);
        } catch (Exception e) {
            try {
                conn.close();
            } catch (IOException ignored) {
                // already failing
            }
            c.close();
            throw new IOException("SMB connection failed: " + e.getMessage(), e);
        }
    }

    /** Splits a remote path into {shareName, pathWithinShare}. */
    private String[] splitPath(String path) {
        String p = path == null ? "" : path.trim().replace('\\', '/');
        while (p.startsWith("/")) {
            p = p.substring(1);
        }
        while (p.endsWith("/")) {
            p = p.substring(0, p.length() - 1);
        }
        if (p.isEmpty()) {
            throw new IllegalArgumentException(
                    "SMB path must include a share, e.g. /share or /share/folder (use 'Go to' to enter it)");
        }
        int idx = p.indexOf('/');
        if (idx < 0) {
            return new String[]{p, ""};
        }
        return new String[]{p.substring(0, idx), p.substring(idx + 1)};
    }

    private synchronized DiskShare share(String name) {
        DiskShare s = shares.get(name);
        if (s == null) {
            s = (DiskShare) session.connectShare(name);
            shares.put(name, s);
        }
        return s;
    }

    private static boolean isDirectory(long attrs) {
        return (attrs & FILE_ATTR_DIRECTORY) != 0;
    }

    @Override
    public String pwd() {
        return "/";
    }

    @Override
    public synchronized List<RemoteEntry> list(String path) throws IOException {
        String[] sp = splitPath(path);
        DiskShare share = share(sp[0]);
        List<RemoteEntry> out = new ArrayList<>();
        for (FileIdBothDirectoryInformation info : share.list(sp[1])) {
            String name = info.getFileName();
            if (name == null || ".".equals(name) || "..".equals(name)) {
                continue;
            }
            boolean dir = isDirectory(info.getFileAttributes());
            Date modified = info.getLastWriteTime() == null ? null : info.getLastWriteTime().toDate();
            out.add(new RemoteEntry(name, dir, dir ? -1 : info.getEndOfFile(), modified));
        }
        return out;
    }

    @Override
    public synchronized void makeDirectory(String path) throws IOException {
        String[] sp = splitPath(path);
        share(sp[0]).mkdir(sp[1]);
    }

    @Override
    public synchronized void delete(String path, boolean isDir) throws IOException {
        String[] sp = splitPath(path);
        DiskShare share = share(sp[0]);
        if (isDir) {
            share.rmdir(sp[1], false);
        } else {
            share.rm(sp[1]);
        }
    }

    @Override
    public synchronized void rename(String from, String to) throws IOException {
        String[] sp = splitPath(from);
        String newName = to;
        int idx = to.lastIndexOf('/');
        if (idx >= 0) {
            newName = to.substring(idx + 1);
        }
        if (newName.isEmpty()) {
            throw new IOException("Cannot rename to an empty name");
        }
        share(sp[0]).setFileInformation(sp[1], new FileRenameInformation(false, 0, newName));
    }

    @Override
    public synchronized void upload(Path local, String remotePath, ProgressListener progress) throws IOException {
        String[] sp = splitPath(remotePath);
        DiskShare share = share(sp[0]);
        File file = share.openFile(sp[1],
                EnumSet.of(AccessMask.GENERIC_WRITE),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OVERWRITE_IF,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE));
        long size = Files.size(local);
        try (InputStream in = Files.newInputStream(local);
             OutputStream out = file.getOutputStream()) {
            byte[] buf = new byte[65536];
            long count = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                count += n;
                if (progress != null) {
                    progress.progress(count, size);
                }
            }
            out.flush();
        }
    }

    @Override
    public synchronized void download(String remotePath, Path local, ProgressListener progress) throws IOException {
        String[] sp = splitPath(remotePath);
        DiskShare share = share(sp[0]);
        File file = share.openFile(sp[1],
                EnumSet.of(AccessMask.GENERIC_READ),
                EnumSet.of(FileAttributes.FILE_ATTRIBUTE_NORMAL),
                EnumSet.of(SMB2ShareAccess.FILE_SHARE_READ, SMB2ShareAccess.FILE_SHARE_WRITE),
                SMB2CreateDisposition.FILE_OPEN,
                EnumSet.of(SMB2CreateOptions.FILE_NON_DIRECTORY_FILE));
        try (InputStream in = file.getInputStream();
             OutputStream out = Files.newOutputStream(local)) {
            byte[] buf = new byte[65536];
            long count = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                count += n;
                if (progress != null) {
                    progress.progress(count, -1);
                }
            }
            out.flush();
        }
    }

    @Override
    public synchronized void close() throws IOException {
        IOException first = null;
        try {
            session.logoff();
        } catch (IOException e) {
            first = e;
        }
        try {
            connection.close();
        } catch (IOException e) {
            if (first == null) {
                first = e;
            }
        }
        client.close();
        if (first != null) {
            throw first;
        }
    }
}
