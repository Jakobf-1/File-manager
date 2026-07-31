package ftpmanager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.apache.commons.net.ftp.FTP;
import org.apache.commons.net.ftp.FTPClient;
import org.apache.commons.net.ftp.FTPFile;
import org.apache.commons.net.ftp.FTPSClient;

/**
 * Holds FTP connection parameters and provides a set of blocking
 * operations. Every operation opens a fresh connection, so long running
 * transfers never block the UI thread. Connections are managed here.
 */
public final class FtpSession {

    public final String host;
    public final int port;
    public final String user;
    public final String pass;
    public final boolean useTls;
    public final boolean passive;

    public FtpSession(String host, int port, String user, String pass, boolean useTls, boolean passive) {
        this.host = host;
        this.port = port;
        this.user = user == null ? "" : user;
        this.pass = pass == null ? "" : pass;
        this.useTls = useTls;
        this.passive = passive;
    }

    /** Opens a connection and logs in. Throws on any failure. */
    public FTPClient connect() throws IOException {
        FTPClient client;
        if (useTls) {
            FTPSClient tls = new FTPSClient("TLS");
            tls.setHostnameVerifier((h, s) -> true);
            client = tls;
        } else {
            client = new FTPClient();
        }
        client.setConnectTimeout(15000);
        client.setDataTimeout(30000);
        client.setDefaultTimeout(60000);
        client.setControlKeepAliveTimeout(60);
        client.connect(host, port);
        if (!client.login(user, pass)) {
            client.disconnect();
            throw new IOException("Login failed (bad user name or password)");
        }
        if (passive) {
            client.enterLocalPassiveMode();
        } else {
            client.enterLocalActiveMode();
        }
        client.setFileType(FTP.BINARY_FILE_TYPE);
        client.setControlEncoding("UTF-8");
        return client;
    }

    public static FTPFile[] list(FtpSession session) throws IOException {
        FTPClient c = session.connect();
        try {
            return c.listFiles();
        } finally {
            c.disconnect();
        }
    }

    public static FTPFile[] list(FtpSession session, String path) throws IOException {
        FTPClient c = session.connect();
        try {
            return c.listFiles(path);
        } finally {
            c.disconnect();
        }
    }

    public static String pwd(FtpSession session) throws IOException {
        FTPClient c = session.connect();
        try {
            String p = c.printWorkingDirectory();
            return p == null ? "/" : p;
        } finally {
            c.disconnect();
        }
    }

    public static void changeDirectory(FtpSession session, String path) throws IOException {
        FTPClient c = session.connect();
        try {
            if (!c.changeWorkingDirectory(path)) {
                throw new IOException("Cannot enter directory: " + path);
            }
        } finally {
            c.disconnect();
        }
    }

    public static void makeDirectory(FtpSession session, String name) throws IOException {
        FTPClient c = session.connect();
        try {
            if (!c.makeDirectory(name)) {
                throw new IOException("Cannot create directory: " + name);
            }
        } finally {
            c.disconnect();
        }
    }

    public static void delete(FtpSession session, String name, boolean isDir) throws IOException {
        FTPClient c = session.connect();
        try {
            boolean ok = isDir ? c.removeDirectory(name) : c.deleteFile(name);
            if (!ok) {
                throw new IOException("Cannot delete: " + name);
            }
        } finally {
            c.disconnect();
        }
    }

    public static void rename(FtpSession session, String from, String to) throws IOException {
        FTPClient c = session.connect();
        try {
            if (!c.rename(from, to)) {
                throw new IOException("Cannot rename " + from + " to " + to);
            }
        } finally {
            c.disconnect();
        }
    }

    public static void upload(FtpSession session, Path local, String remoteName, ProgressListener progress)
            throws IOException {
        FTPClient c = session.connect();
        try {
            long size = Files.size(local);
            try (InputStream in = Files.newInputStream(local, StandardOpenOption.READ);
                 ProgressInputStream pin = new ProgressInputStream(in, size, progress)) {
                if (!c.storeFile(remoteName, pin)) {
                    throw new IOException("Upload failed: " + c.getReplyString());
                }
            }
        } finally {
            c.disconnect();
        }
    }

    public static void download(FtpSession session, String remoteName, Path local, ProgressListener progress)
            throws IOException {
        FTPClient c = session.connect();
        try {
            try (OutputStream out = Files.newOutputStream(local, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                 ProgressOutputStream pout = new ProgressOutputStream(out, progress)) {
                if (!c.retrieveFile(remoteName, pout)) {
                    throw new IOException("Download failed: " + c.getReplyString());
                }
            }
        } finally {
            c.disconnect();
        }
    }

    /** Counts bytes read and reports progress (for uploads). */    static final class ProgressInputStream extends java.io.FilterInputStream {
        private final long total;
        private long count;
        private final ProgressListener listener;

        ProgressInputStream(InputStream in, long total, ProgressListener listener) {
            super(in);
            this.total = total;
            this.listener = listener;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0) {
                count++;
                report();
            }
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) {
                count += n;
                report();
            }
            return n;
        }

        private void report() {
            if (listener != null) {
                listener.progress(count, total);
            }
        }
    }

    /** Counts bytes written and reports progress (for downloads). */
    static final class ProgressOutputStream extends java.io.FilterOutputStream {
        private long count;
        private final ProgressListener listener;

        ProgressOutputStream(OutputStream out, ProgressListener listener) {
            super(out);
            this.listener = listener;
        }

        @Override
        public void write(int b) throws IOException {
            super.write(b);
            count++;
            report();
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            super.write(b, off, len);
            count += len;
            report();
        }

        private void report() {
            if (listener != null) {
                listener.progress(count, count);
            }
        }
    }

    public static String humanSize(long size) {
        if (size < 0) {
            return "-";
        }
        double v = size;
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        int u = 0;
        while (v >= 1024 && u < units.length - 1) {
            v /= 1024;
            u++;
        }
        if (u == 0) {
            return v + " B";
        }
        return String.format("%.1f %s", v, units[u]);
    }
}
