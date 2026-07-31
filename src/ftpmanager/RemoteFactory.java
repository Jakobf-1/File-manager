package ftpmanager;

import java.awt.Component;
import java.io.IOException;

/** Creates {@link Remote} instances based on the selected protocol. */
public final class RemoteFactory {

    public static final String PROTOCOL_FTP = "FTP";
    public static final String PROTOCOL_SFTP = "SFTP";
    public static final String PROTOCOL_SMB = "SMB";

    public static String[] protocols() {
        return new String[]{PROTOCOL_FTP, PROTOCOL_SFTP, PROTOCOL_SMB};
    }

    public static int defaultPort(String protocol) {
        if (PROTOCOL_SFTP.equals(protocol)) {
            return 22;
        }
        if (PROTOCOL_SMB.equals(protocol)) {
            return 445;
        }
        return 21;
    }

    /**
     * Opens a remote connection. FTP/FTPS is chosen when the protocol is
     * FTP and {@code useTls} is true.
     */
    public static Remote connect(String protocol, String host, int port, String user, String pass,
                                 boolean useTls, boolean passive, Component parent) throws IOException {
        if (PROTOCOL_SFTP.equals(protocol)) {
            return SftpRemote.open(host, port, user, pass, parent);
        }
        if (PROTOCOL_SMB.equals(protocol)) {
            return SmbRemote.open(host, port, user, pass);
        }
        return new FtpRemote(host, port, user, pass, useTls, passive);
    }

    private RemoteFactory() {
    }
}
