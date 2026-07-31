package ftpmanager;

import java.awt.Component;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Vector;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpATTRS;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.SftpProgressMonitor;
import com.jcraft.jsch.UserInfo;

/**
 * SFTP (SSH file transfer) implementation of {@link Remote}. Uses a single
 * persistent SSH session and synchronizes access to the SFTP channel.
 * Unknown host keys are verified against ~/.ftpmanager/known_hosts and the
 * user is asked to accept new hosts on first connect.
 */
public final class SftpRemote implements Remote {

    private final Session ssh;
    private final ChannelSftp ch;

    private SftpRemote(Session ssh, ChannelSftp ch) {
        this.ssh = ssh;
        this.ch = ch;
    }

    public static SftpRemote open(String host, int port, String user, String pass, Component parent)
            throws IOException {
        try {
            JSch jsch = new JSch();
            Path kh = Paths.get(System.getProperty("user.home"), ".ftpmanager", "known_hosts");
            Files.createDirectories(kh.getParent());
            if (!Files.exists(kh)) {
                Files.createFile(kh);
            }
            jsch.setKnownHosts(kh.toString());

            Session s = jsch.getSession(user, host, port);
            s.setPassword(pass == null ? "" : pass);
            s.setConfig("StrictHostKeyChecking", "ask");
            if (parent != null) {
                s.setUserInfo(new HostKeyPrompt(parent));
            }
            s.connect();
            ChannelSftp c = (ChannelSftp) s.openChannel("sftp");
            c.connect();
            return new SftpRemote(s, c);
        } catch (JSchException e) {
            throw new IOException("SFTP connection failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized String pwd() throws IOException {
        try {
            return ch.pwd();
        } catch (SftpException e) {
            throw new IOException("SFTP pwd failed: " + e.getMessage(), e);
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public synchronized List<RemoteEntry> list(String path) throws IOException {
        try {
            Vector<ChannelSftp.LsEntry> v = ch.ls(path);
            List<RemoteEntry> out = new ArrayList<>();
            for (ChannelSftp.LsEntry le : v) {
                String name = le.getFilename();
                if (".".equals(name) || "..".equals(name)) {
                    continue;
                }
                SftpATTRS a = le.getAttrs();
                out.add(new RemoteEntry(name, a.isDir(), a.isDir() ? -1 : a.getSize(),
                        new Date((long) a.getMTime() * 1000)));
            }
            return out;
        } catch (SftpException e) {
            throw new IOException("SFTP listing failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void makeDirectory(String path) throws IOException {
        try {
            ch.mkdir(path);
        } catch (SftpException e) {
            throw new IOException("SFTP mkdir failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void delete(String path, boolean isDir) throws IOException {
        try {
            if (isDir) {
                ch.rmdir(path);
            } else {
                ch.rm(path);
            }
        } catch (SftpException e) {
            throw new IOException("SFTP delete failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void rename(String from, String to) throws IOException {
        try {
            ch.rename(from, to);
        } catch (SftpException e) {
            throw new IOException("SFTP rename failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void upload(Path local, String remotePath, ProgressListener progress) throws IOException {
        try (InputStream in = Files.newInputStream(local)) {
            ch.put(in, remotePath, new Monitor(progress), ChannelSftp.OVERWRITE);
        } catch (SftpException e) {
            throw new IOException("SFTP upload failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void download(String remotePath, Path local, ProgressListener progress) throws IOException {
        try (OutputStream out = Files.newOutputStream(local,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ch.get(remotePath, out, new Monitor(progress));
        } catch (SftpException e) {
            throw new IOException("SFTP download failed: " + e.getMessage(), e);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        try {
            ch.disconnect();
        } finally {
            ssh.disconnect();
        }
    }

    private static final class Monitor implements SftpProgressMonitor {
        private final ProgressListener listener;
        private long max;

        Monitor(ProgressListener listener) {
            this.listener = listener;
        }

        @Override
        public void init(int op, String src, String dest, long max) {
            this.max = max;
        }

        @Override
        public boolean count(long count) {
            if (listener != null) {
                listener.progress(count, max);
            }
            return true;
        }

        @Override
        public void end() {
        }
    }

    /** Prompts the user to accept an unknown SSH host key. */
    private static final class HostKeyPrompt implements UserInfo {
        private final Component parent;

        HostKeyPrompt(Component parent) {
            this.parent = parent;
        }

        @Override
        public boolean promptYesNo(String message) {
            final boolean[] ok = {false};
            try {
                SwingUtilities.invokeAndWait(() -> {
                    int r = JOptionPane.showConfirmDialog(parent, message, "Unknown host key",
                            JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
                    ok[0] = r == JOptionPane.OK_OPTION;
                });
            } catch (Exception e) {
                ok[0] = false;
            }
            return ok[0];
        }

        @Override
        public String getPassword() {
            return null;
        }

        @Override
        public boolean promptPassword(String message) {
            return false;
        }

        @Override
        public boolean promptPassphrase(String message) {
            return false;
        }

        @Override
        public String getPassphrase() {
            return null;
        }

        @Override
        public void showMessage(String message) {
        }
    }
}
