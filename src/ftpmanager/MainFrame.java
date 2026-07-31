package ftpmanager;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToolBar;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.table.AbstractTableModel;

/**
 * GUI FTP manager. Local files on the left, remote files on the right.
 * All network work runs on background threads so the UI never freezes.
 */
public class MainFrame extends JFrame {

    private static final long serialVersionUID = 1L;

    private final JTextField hostField = new JTextField(16);
    private final JTextField portField = new JTextField("21", 4);
    private final JTextField userField = new JTextField("anonymous", 12);
    private final JPasswordField passField = new JPasswordField(12);
    private final JCheckBox tlsCheck = new JCheckBox("TLS", false);
    private final JCheckBox passiveCheck = new JCheckBox("Passive", true);
    private final JButton connectBtn = new JButton("Connect");
    private final JButton disconnectBtn = new JButton("Disconnect");

    private final JComboBox<ServerStore.Entry> serverCombo = new JComboBox<>();
    private final JButton saveServerBtn = new JButton("Save Server");
    private final JButton removeServerBtn = new JButton("Remove Server");
    private final JComboBox<String> protocolCombo = new JComboBox<>(RemoteFactory.protocols());
    private final JButton goToBtn = new JButton("Go to");

    private List<ServerStore.Entry> savedServers = new ArrayList<>();
    private List<ServerStore.Entry> recentServers = new ArrayList<>();
    private ServerStore.Entry lastSelection;
    private boolean updatingCombo;

    private final JLabel remotePathLabel = new JLabel("/");
    private final JLabel localPathLabel = new JLabel("");

    private final JTable remoteTable = new JTable();
    private final JTable localTable = new JTable();
    private final RemoteTableModel remoteModel = new RemoteTableModel();
    private final LocalTableModel localModel = new LocalTableModel();

    private final JButton upBtn = new JButton("Up");
    private final JButton refreshBtn = new JButton("Refresh");
    private final JButton uploadBtn = new JButton("Upload");
    private final JButton downloadBtn = new JButton("Download");
    private final JButton deleteBtn = new JButton("Delete");
    private final JButton renameBtn = new JButton("Rename");
    private final JButton mkdirBtn = new JButton("New Folder");
    private final JButton localUpBtn = new JButton("Up");
    private final JButton localRefreshBtn = new JButton("Refresh");

    private final JProgressBar progressBar = new JProgressBar();
    private final JLabel statusLabel = new JLabel("Not connected");

    private final JTextArea logArea = new JTextArea();
    private final JButton clearLogBtn = new JButton("Clear log");

    private Remote remote;
    private volatile boolean connected;
    private volatile boolean busy;

    private String remotePath = "/";
    private Path localDir = Paths.get(System.getProperty("user.home"));

    public MainFrame() {
        super("FTP Manager");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1150, 720);
        setLocationRelativeTo(null);

        getContentPane().add(buildConnectionBar(), BorderLayout.NORTH);
        getContentPane().add(buildSplit(), BorderLayout.CENTER);
        getContentPane().add(buildStatusArea(), BorderLayout.SOUTH);

        configureTables();
        loadServers();
        updateConnectionState();
        refreshLocal();
        logOk("Ready. Fill in the server details and press Connect.");
    }

    // ------------------------------------------------------------------ UI

    private JPanel buildConnectionBar() {
        JPanel bar = new JPanel();
        bar.setBorder(BorderFactory.createTitledBorder("Connection"));
        bar.setLayout(new BoxLayout(bar, BoxLayout.Y_AXIS));

        JPanel row1 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        row1.add(new JLabel("Server:"));
        serverCombo.setPrototypeDisplayValue(new ServerStore.Entry());
        serverCombo.setPreferredSize(new Dimension(250, 26));
        serverCombo.setRenderer(new ServerRenderer());
        serverCombo.addActionListener(e -> onServerSelected());
        row1.add(serverCombo);
        saveServerBtn.addActionListener(e -> saveServer());
        saveServerBtn.setToolTipText("Save the current connection details as a named server");
        removeServerBtn.addActionListener(e -> removeServer());
        removeServerBtn.setToolTipText("Remove the selected saved server");
        row1.add(saveServerBtn);
        row1.add(removeServerBtn);
        row1.add(new JLabel("Type:"));
        protocolCombo.addActionListener(e -> onProtocolChanged());
        row1.add(protocolCombo);
        row1.add(new JLabel("Host:"));
        row1.add(hostField);
        row1.add(new JLabel("Port:"));
        row1.add(portField);

        JPanel row2 = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
        row2.add(new JLabel("User:"));
        row2.add(userField);
        row2.add(new JLabel("Password:"));
        row2.add(passField);
        row2.add(tlsCheck);
        row2.add(passiveCheck);
        connectBtn.addActionListener(e -> connect());
        disconnectBtn.addActionListener(e -> disconnect());
        disconnectBtn.setEnabled(false);
        row2.add(connectBtn);
        row2.add(disconnectBtn);

        bar.add(row1);
        bar.add(row2);
        return bar;
    }

    // ------------------------------------------------------------------ servers

    private void loadServers() {
        savedServers = ServerStore.loadSaved();
        recentServers = ServerStore.loadRecent();
        if (recentServers.isEmpty() && savedServers.isEmpty()) {
            lastSelection = null;
        } else {
            lastSelection = recentServers.isEmpty() ? savedServers.get(0) : recentServers.get(0);
        }
        refreshServerCombo();
        if (lastSelection != null) {
            onServerSelected();
        }
    }

    private void refreshServerCombo() {
        updatingCombo = true;
        serverCombo.removeAllItems();
        for (ServerStore.Entry e : savedServers) {
            serverCombo.addItem(e);
        }
        if (!savedServers.isEmpty()) {
            ServerStore.Entry sep = new ServerStore.Entry();
            sep.separator = true;
            serverCombo.addItem(sep);
        }
        for (ServerStore.Entry e : recentServers) {
            serverCombo.addItem(e);
        }
        if (lastSelection != null) {
            serverCombo.setSelectedItem(lastSelection);
        }
        updatingCombo = false;
    }

    private void onServerSelected() {
        if (updatingCombo) {
            return;
        }
        Object o = serverCombo.getSelectedItem();
        if (o == null) {
            return;
        }
        ServerStore.Entry e = (ServerStore.Entry) o;
        if (e.separator) {
            updatingCombo = true;
            serverCombo.setSelectedItem(lastSelection);
            updatingCombo = false;
            return;
        }
        lastSelection = e;
        protocolCombo.setSelectedItem(e.protocol == null || e.protocol.isEmpty() ? "FTP" : e.protocol);
        hostField.setText(e.host);
        portField.setText(String.valueOf(e.port));
        userField.setText(e.user);
        if (e.password != null && !e.password.isEmpty()) {
            passField.setText(e.password);
        }
        tlsCheck.setSelected(e.tls);
        passiveCheck.setSelected(e.passive);
        updateConnectionState();
    }

    private void onProtocolChanged() {
        Object o = protocolCombo.getSelectedItem();
        String protocol = o == null ? "FTP" : o.toString();
        portField.setText(String.valueOf(RemoteFactory.defaultPort(protocol)));
        updateConnectionState();
    }

    private void saveServer() {
        if (busy) {
            return;
        }
        String host = hostField.getText().trim();
        if (host.isEmpty()) {
            logErr("Enter a host name before saving a server.");
            return;
        }
        ServerStore.Entry e = new ServerStore.Entry();
        e.protocol = currentProtocol();
        e.host = host;
        e.port = parsePort();
        e.user = userField.getText().trim();
        e.password = new String(passField.getPassword());
        e.tls = tlsCheck.isSelected();
        e.passive = passiveCheck.isSelected();
        String name = JOptionPane.showInputDialog(this, "Name for this server (e.g. \"Work NAS\"):", host);
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        e.name = name.trim();
        savedServers.removeIf(x -> x.name.equals(e.name));
        savedServers.add(e);
        ServerStore.saveSaved(savedServers);
        lastSelection = e;
        refreshServerCombo();
        logOk("Server \"" + e.name + "\" saved to " + ServerStore.filePath());
    }

    private void removeServer() {
        if (busy) {
            return;
        }
        Object o = serverCombo.getSelectedItem();
        if (o == null) {
            return;
        }
        ServerStore.Entry e = (ServerStore.Entry) o;
        if (e.separator) {
            return;
        }
        if (e.name == null) {
            logErr("Only saved servers can be removed.");
            return;
        }
        int answer = JOptionPane.showConfirmDialog(this, "Remove saved server \"" + e.name + "\"?",
                "Remove server", JOptionPane.OK_CANCEL_OPTION);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        savedServers.removeIf(x -> x.name.equals(e.name));
        ServerStore.saveSaved(savedServers);
        lastSelection = savedServers.isEmpty()
                ? (recentServers.isEmpty() ? null : recentServers.get(0))
                : savedServers.get(0);
        refreshServerCombo();
        logOk("Removed server \"" + e.name + "\".");
    }

    private static final class ServerRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof ServerStore.Entry) {
                ServerStore.Entry e = (ServerStore.Entry) value;
                if (e.separator) {
                    setText("==========================");
                } else {
                    String proto = e.protocol == null || e.protocol.isEmpty() ? "FTP" : e.protocol;
                    String label = "[" + proto + "] " + e.host + ":" + e.port
                            + " (" + (e.user.isEmpty() ? "anonymous" : e.user) + ")";
                    setText(e.name != null ? e.name + " " + label : label);
                    setToolTipText(e.host);
                }
            }
            return this;
        }
    }

    private int parsePort() {
        try {
            return Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException e) {
            return 21;
        }
    }

    private String currentProtocol() {
        Object o = protocolCombo.getSelectedItem();
        return o == null ? "FTP" : o.toString();
    }

    private JSplitPane buildSplit() {
        JPanel local = buildLocalPanel();
        JPanel remote = buildRemotePanel();
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, local, remote);
        split.setResizeWeight(0.5);
        split.setDividerLocation(500);
        return split;
    }

    private JPanel buildLocalPanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder("Local"));
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        localUpBtn.addActionListener(e -> navigateLocal(localDir.getParent()));
        localRefreshBtn.addActionListener(e -> refreshLocal());
        uploadBtn.addActionListener(e -> upload());
        uploadBtn.setToolTipText("Upload selected local items to current remote folder");
        tb.add(localUpBtn);
        tb.add(localRefreshBtn);
        tb.addSeparator();
        tb.add(uploadBtn);
        JPanel top = new JPanel(new BorderLayout());
        top.add(tb, BorderLayout.NORTH);
        top.add(localPathLabel, BorderLayout.SOUTH);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(localTable), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildRemotePanel() {
        JPanel p = new JPanel(new BorderLayout());
        p.setBorder(BorderFactory.createTitledBorder("Remote"));
        JToolBar tb = new JToolBar();
        tb.setFloatable(false);
        upBtn.addActionListener(e -> navigateRemoteUp());
        refreshBtn.addActionListener(e -> refreshRemote());
        goToBtn.addActionListener(e -> goTo());
        goToBtn.setToolTipText("Jump to a remote path (for SMB enter the share, e.g. /public)");
        downloadBtn.addActionListener(e -> download());
        downloadBtn.setToolTipText("Download selected remote items to current local folder");
        deleteBtn.addActionListener(e -> delete());
        renameBtn.addActionListener(e -> rename());
        mkdirBtn.addActionListener(e -> mkdir());
        tb.add(upBtn);
        tb.add(refreshBtn);
        tb.add(goToBtn);
        tb.addSeparator();
        tb.add(downloadBtn);
        tb.add(deleteBtn);
        tb.add(renameBtn);
        tb.add(mkdirBtn);
        JPanel top = new JPanel(new BorderLayout());
        top.add(tb, BorderLayout.NORTH);
        top.add(remotePathLabel, BorderLayout.SOUTH);
        p.add(top, BorderLayout.NORTH);
        p.add(new JScrollPane(remoteTable), BorderLayout.CENTER);
        return p;
    }

    private JPanel buildStatusArea() {
        JPanel p = new JPanel(new BorderLayout());
        JPanel status = new JPanel(new BorderLayout());
        status.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
        status.add(statusLabel, BorderLayout.WEST);
        status.add(progressBar, BorderLayout.CENTER);
        progressBar.setStringPainted(true);

        JPanel logPanel = new JPanel(new BorderLayout());
        logPanel.setBorder(BorderFactory.createTitledBorder("Log"));
        logArea.setEditable(false);
        logArea.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        logArea.setRows(6);
        clearLogBtn.addActionListener(e -> logArea.setText(""));
        JPanel logTop = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 2));
        logTop.add(clearLogBtn);

        p.add(status, BorderLayout.NORTH);
        logPanel.add(logTop, BorderLayout.NORTH);
        logPanel.add(new JScrollPane(logArea), BorderLayout.CENTER);
        p.add(logPanel, BorderLayout.CENTER);
        return p;
    }

    private void configureTables() {
        remoteTable.setModel(remoteModel);
        localTable.setModel(localModel);
        remoteTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        localTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        remoteTable.setAutoCreateRowSorter(true);
        localTable.setAutoCreateRowSorter(true);

        remoteTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = remoteTable.getSelectedRow();
                    if (row < 0) {
                        return;
                    }
                    RemoteEntry f = remoteModel.at(remoteTable.convertRowIndexToModel(row));
                    if (f.directory) {
                        navigateRemoteInto(f.name);
                    } else {
                        download();
                    }
                }
            }
        });

        localTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    int row = localTable.getSelectedRow();
                    if (row < 0) {
                        return;
                    }
                    Path p = localModel.at(localTable.convertRowIndexToModel(row));
                    if (Files.isDirectory(p)) {
                        navigateLocal(p);
                    }
                }
            }
        });
    }

    // ------------------------------------------------------------------ state

    private void updateConnectionState() {
        boolean canWork = connected && !busy;
        connectBtn.setEnabled(!connected && !busy);
        disconnectBtn.setEnabled(connected && !busy);
        uploadBtn.setEnabled(canWork);
        downloadBtn.setEnabled(canWork);
        deleteBtn.setEnabled(canWork);
        renameBtn.setEnabled(canWork);
        mkdirBtn.setEnabled(canWork);
        upBtn.setEnabled(canWork);
        refreshBtn.setEnabled(canWork);
        hostField.setEnabled(!connected);
        portField.setEnabled(!connected);
        userField.setEnabled(!connected);
        passField.setEnabled(!connected);
        protocolCombo.setEnabled(!connected);
        tlsCheck.setEnabled(!connected && "FTP".equals(currentProtocol()));
        passiveCheck.setEnabled(!connected);
        serverCombo.setEnabled(!busy);
        saveServerBtn.setEnabled(!busy);
        removeServerBtn.setEnabled(!busy);
        goToBtn.setEnabled(canWork);
        if (!connected) {
            remoteModel.setFiles(new ArrayList<>());
            remotePathLabel.setText("/");
        }
    }

    private void log(String line) {
        SwingUtilities.invokeLater(() -> {
            logArea.append(line + "\n");
            logArea.setCaretPosition(logArea.getDocument().getLength());
        });
    }

    private void logOk(String msg) {
        log("[OK] " + msg);
    }

    private void logErr(String msg) {
        log("[ERROR] " + msg);
    }

    private void setStatus(String msg) {
        SwingUtilities.invokeLater(() -> statusLabel.setText(msg));
    }

    private void setBusy(boolean b) {
        SwingUtilities.invokeLater(() -> {
            busy = b;
            updateConnectionState();
        });
    }

    /** Base class for every background FTP operation. */
    private abstract class FtpTask extends SwingWorker<Void, Void> {
        private final String label;
        private boolean autoRefreshRemote = true;

        FtpTask(String label) {
            this.label = label;
        }

        void setAutoRefreshRemote(boolean autoRefreshRemote) {
            this.autoRefreshRemote = autoRefreshRemote;
        }

        protected void progress(long bytes, long total) {
            int pct = total > 0 ? (int) Math.min(100, bytes * 100 / total) : -1;
            if (pct >= 0) {
                setProgress(pct);
            }
        }

        @Override
        protected Void doInBackground() {
            busy = true;
            SwingUtilities.invokeLater(MainFrame.this::updateConnectionState);
            setStatus(label + "...");
            SwingUtilities.invokeLater(() -> progressBar.setIndeterminate(true));
            try {
                perform();
                logOk(label + " complete");
                setStatus("Done: " + label);
            } catch (Exception e) {
                String m = e.getMessage() == null ? e.toString() : e.getMessage();
                logErr(label + " failed: " + m);
                setStatus("Failed: " + label);
            } finally {
                SwingUtilities.invokeLater(() -> {
                    progressBar.setIndeterminate(false);
                    progressBar.setValue(0);
                });
                setBusy(false);
                if (autoRefreshRemote) {
                    refreshRemote();
                }
                refreshLocal();
            }
            return null;
        }

        protected abstract void perform() throws Exception;
    }

    private void attachProgress(FtpTask task) {
        task.addPropertyChangeListener(evt -> {
            if ("progress".equals(evt.getPropertyName())) {
                progressBar.setIndeterminate(false);
                progressBar.setValue((Integer) evt.getNewValue());
            }
        });
    }

    // ------------------------------------------------------------------ connect

    private void connect() {
        if (busy) {
            return;
        }
        String host = hostField.getText().trim();
        if (host.isEmpty()) {
            logErr("Please enter a host name.");
            return;
        }
        int port = parsePort();
        String user = userField.getText().trim();
        String pass = new String(passField.getPassword());
        String protocol = currentProtocol();
        boolean useTls = tlsCheck.isSelected();
        boolean passive = passiveCheck.isSelected();

        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                busy = true;
                SwingUtilities.invokeLater(MainFrame.this::updateConnectionState);
                setStatus("Connecting to " + host + "...");
                try {
                    Remote r = RemoteFactory.connect(protocol, host, port, user, pass, useTls, passive, MainFrame.this);
                    String p = r.pwd();
                    remote = r;
                    remotePath = p == null || p.isEmpty() ? "/" : p;
                    connected = true;
                    logOk("Connected to " + host + " (" + protocol + (useTls ? "+TLS" : "") + ")");
                } catch (Exception e) {
                    remote = null;
                    connected = false;
                    logErr("Connection failed: " + e.getMessage());
                }
                return null;
            }

            @Override
            protected void done() {
                setBusy(false);
                if (connected) {
                    updateConnectionState();
                    setStatus("Connected to " + host);
                    recordRecent();
                    if (RemoteFactory.PROTOCOL_SMB.equals(protocol)) {
                        promptShare();
                    }
                    refreshRemote();
                } else {
                    setStatus("Not connected");
                }
            }
        }.execute();
    }

    /** SMB connections need a share name; ask for it before browsing. */
    private void promptShare() {
        String current = remotePath == null || remotePath.equals("/") ? "" : remotePath;
        String input = JOptionPane.showInputDialog(this,
                "SMB share name to open (e.g. \"public\" or \"public/docs\"):", current);
        if (input == null || input.trim().isEmpty()) {
            remotePath = "/";
            logOk("Connected to " + hostField.getText().trim()
                    + " - enter a share with 'Go to' or reconnect to choose one.");
            return;
        }
        String share = input.trim().replace('\\', '/');
        while (share.startsWith("/")) {
            share = share.substring(1);
        }
        while (share.endsWith("/")) {
            share = share.substring(0, share.length() - 1);
        }
        remotePath = "/" + share;
        logOk("Opening SMB share " + remotePath);
    }

    /** Remembers the last successful connection at the top of the recent list. */
    private void recordRecent() {
        if (remote == null) {
            return;
        }
        ServerStore.Entry e = new ServerStore.Entry();
        e.protocol = currentProtocol();
        e.host = hostField.getText().trim();
        e.port = parsePort();
        e.user = userField.getText().trim();
        e.tls = tlsCheck.isSelected();
        e.passive = passiveCheck.isSelected();
        ServerStore.addRecent(recentServers, e);
        ServerStore.saveRecent(recentServers);
        lastSelection = e;
        refreshServerCombo();
    }

    private void disconnect() {
        Remote old = remote;
        connected = false;
        remote = null;
        updateConnectionState();
        setStatus("Not connected");
        logOk("Disconnected");
        if (old != null) {
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() {
                    try {
                        old.close();
                    } catch (IOException ignored) {
                        // nothing to do on close failure
                    }
                    return null;
                }
            }.execute();
        }
    }

    // ------------------------------------------------------------------ remote ops

    private void refreshRemote() {
        if (!connected) {
            return;
        }
        Remote r = remote;
        String path = remotePath;
        FtpTask task = new FtpTask("Listing " + path) {
            @Override
            protected void perform() throws Exception {
                List<RemoteEntry> list = r.list(path);
                list.sort(Comparator
                        .comparing((RemoteEntry e) -> !e.directory)
                        .thenComparing(e -> e.name.toLowerCase()));
                SwingUtilities.invokeLater(() -> {
                    remoteModel.setFiles(list);
                    remotePathLabel.setText(path);
                });
            }
        };
        task.setAutoRefreshRemote(false);
        attachProgress(task);
        task.execute();
    }

    private void navigateRemoteInto(String name) {
        if (!connected || busy) {
            return;
        }
        remotePath = joinRemote(remotePath, name);
        refreshRemote();
    }

    private void navigateRemoteUp() {
        if (!connected) {
            return;
        }
        String parent = parentOf(remotePath);
        if (!parent.equals(remotePath)) {
            remotePath = parent;
            refreshRemote();
        }
    }

    private void goTo() {
        if (!connected || busy) {
            return;
        }
        String input = JOptionPane.showInputDialog(this, "Remote path:", remotePath);
        if (input == null) {
            return;
        }
        String p = input.trim().replace('\\', '/');
        if (p.isEmpty()) {
            return;
        }
        if (!p.startsWith("/")) {
            p = "/" + p;
        }
        remotePath = p;
        refreshRemote();
    }

    private void upload() {
        if (!connected || busy) {
            return;
        }
        int[] rows = localTable.getSelectedRows();
        if (rows.length == 0) {
            logErr("Select local files to upload.");
            return;
        }
        Remote r = remote;
        String base = remotePath;
        List<Path> selected = new ArrayList<>();
        for (int row : rows) {
            selected.add(localModel.at(localTable.convertRowIndexToModel(row)));
        }
        FtpTask task = new FtpTask("Upload") {
            @Override
            protected void perform() throws Exception {
                List<UploadTask> files = new ArrayList<>();
                List<String> dirs = new ArrayList<>();
                for (Path sel : selected) {
                    collectUpload(sel, base, files, dirs);
                }
                for (String d : dirs) {
                    try {
                        r.makeDirectory(d);
                    } catch (IOException ignore) {
                        // directory may already exist
                    }
                }
                int i = 0;
                for (UploadTask t : files) {
                    i++;
                    setStatus("Uploading " + t.local.getFileName() + " (" + i + "/" + files.size() + ")");
                    r.upload(t.local, t.remotePath, (b, tot) -> progress(b, tot));
                }
            }
        };
        attachProgress(task);
        task.execute();
    }

    private void download() {
        if (!connected || busy) {
            return;
        }
        int[] rows = remoteTable.getSelectedRows();
        if (rows.length == 0) {
            logErr("Select remote files to download.");
            return;
        }
        Remote r = remote;
        String base = remotePath;
        Path localBase = localDir;
        List<RemoteEntry> selected = new ArrayList<>();
        for (int row : rows) {
            selected.add(remoteModel.at(remoteTable.convertRowIndexToModel(row)));
        }
        FtpTask task = new FtpTask("Download") {
            @Override
            protected void perform() throws Exception {
                List<DownloadTask> files = new ArrayList<>();
                for (RemoteEntry sel : selected) {
                    collectDownload(r, base, sel.name, sel.directory, localBase, files);
                }
                int i = 0;
                for (DownloadTask t : files) {
                    i++;
                    setStatus("Downloading " + t.remotePath + " (" + i + "/" + files.size() + ")");
                    r.download(t.remotePath, t.localPath, (b, tot) -> progress(b, tot));
                }
            }
        };
        attachProgress(task);
        task.execute();
    }

    private void delete() {
        if (!connected || busy) {
            return;
        }
        int[] rows = remoteTable.getSelectedRows();
        if (rows.length == 0) {
            logErr("Select remote items to delete.");
            return;
        }
        List<String> names = new ArrayList<>();
        for (int r : rows) {
            names.add(remoteModel.at(remoteTable.convertRowIndexToModel(r)).name);
        }
        int answer = JOptionPane.showConfirmDialog(this,
                "Delete " + names.size() + " item(s) from the server?", "Confirm delete",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (answer != JOptionPane.OK_OPTION) {
            return;
        }
        Remote r = remote;
        List<RemoteEntry> files = new ArrayList<>();
        for (int row : rows) {
            files.add(remoteModel.at(remoteTable.convertRowIndexToModel(row)));
        }
        FtpTask task = new FtpTask("Delete") {
            @Override
            protected void perform() throws Exception {
                for (RemoteEntry f : files) {
                    String path = joinRemote(remotePath, f.name);
                    log("Deleting " + path + (f.directory ? " (dir)" : ""));
                    r.delete(path, f.directory);
                }
            }
        };
        attachProgress(task);
        task.execute();
    }

    private void rename() {
        if (!connected || busy) {
            return;
        }
        int row = remoteTable.getSelectedRow();
        if (row < 0) {
            logErr("Select one remote item to rename.");
            return;
        }
        RemoteEntry f = remoteModel.at(remoteTable.convertRowIndexToModel(row));
        String newName = JOptionPane.showInputDialog(this, "New name:", f.name);
        if (newName == null || newName.trim().isEmpty() || newName.equals(f.name)) {
            return;
        }
        Remote r = remote;
        String from = joinRemote(remotePath, f.name);
        String to = joinRemote(remotePath, newName.trim());
        FtpTask task = new FtpTask("Rename") {
            @Override
            protected void perform() throws Exception {
                r.rename(from, to);
            }
        };
        attachProgress(task);
        task.execute();
    }

    private void mkdir() {
        if (!connected || busy) {
            return;
        }
        String name = JOptionPane.showInputDialog(this, "Folder name:", "newfolder");
        if (name == null || name.trim().isEmpty()) {
            return;
        }
        Remote r = remote;
        String path = joinRemote(remotePath, name.trim());
        FtpTask task = new FtpTask("New folder") {
            @Override
            protected void perform() throws Exception {
                r.makeDirectory(path);
            }
        };
        attachProgress(task);
        task.execute();
    }

    // ------------------------------------------------------------------ local ops

    private void refreshLocal() {
        try {
            List<Path> entries = new ArrayList<>();
            try (Stream<Path> s = Files.list(localDir)) {
                entries = s.collect(Collectors.toList());
            }
            entries.sort(Comparator
                    .comparing((Path p) -> !Files.isDirectory(p))
                    .thenComparing(p -> p.getFileName().toString().toLowerCase()));
            localModel.setPaths(entries);
            localPathLabel.setText(localDir.toString());
        } catch (IOException e) {
            logErr("Cannot read local folder: " + e.getMessage());
        }
    }

    private void navigateLocal(Path target) {
        if (target == null || !Files.isDirectory(target)) {
            return;
        }
        localDir = target.toAbsolutePath().normalize();
        refreshLocal();
    }

    // ------------------------------------------------------------------ helpers

    private static final class UploadTask {
        final Path local;
        final String remotePath;

        UploadTask(Path local, String remotePath) {
            this.local = local;
            this.remotePath = remotePath;
        }
    }

    private static final class DownloadTask {
        final String remotePath;
        final Path localPath;

        DownloadTask(String remotePath, Path localPath) {
            this.remotePath = remotePath;
            this.localPath = localPath;
        }
    }

    private void collectUpload(Path local, String remoteTarget, List<UploadTask> files, List<String> dirs)
            throws IOException {
        if (Files.isDirectory(local)) {
            dirs.add(remoteTarget);
            try (Stream<Path> s = Files.list(local)) {
                for (Path child : s.collect(Collectors.toList())) {
                    collectUpload(child, joinRemote(remoteTarget, child.getFileName().toString()), files, dirs);
                }
            }
        } else {
            files.add(new UploadTask(local, remoteTarget));
        }
    }

    private void collectDownload(Remote r, String remoteBase, String name, boolean isDir, Path localBase,
                                 List<DownloadTask> files) throws IOException {
        Path localChild = localBase.resolve(name);
        if (isDir) {
            Files.createDirectories(localChild);
            List<RemoteEntry> children = r.list(joinRemote(remoteBase, name));
            for (RemoteEntry child : children) {
                if (".".equals(child.name) || "..".equals(child.name)) {
                    continue;
                }
                collectDownload(r, joinRemote(remoteBase, name), child.name, child.directory,
                        localChild, files);
            }
        } else {
            files.add(new DownloadTask(joinRemote(remoteBase, name), localChild));
        }
    }

    private static String joinRemote(String base, String name) {
        if (name == null || name.isEmpty() || ".".equals(name)) {
            return base;
        }
        if (base == null || base.isEmpty() || "/".equals(base)) {
            return "/" + name;
        }
        return base.endsWith("/") ? base + name : base + "/" + name;
    }

    private static String parentOf(String path) {
        if (path == null || path.equals("/")) {
            return "/";
        }
        int idx = path.lastIndexOf('/');
        if (idx <= 0) {
            return "/";
        }
        return path.substring(0, idx);
    }

    // ------------------------------------------------------------------ models

    static String fmtDate(Date d) {
        return d == null ? "-" : new SimpleDateFormat("yyyy-MM-dd HH:mm").format(d);
    }

    static String typeOf(boolean isDir) {
        return isDir ? "Folder" : "File";
    }

    private static final class RemoteTableModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLS = {"Name", "Size", "Type", "Modified"};
        private final List<RemoteEntry> entries = new ArrayList<>();

        void setFiles(List<RemoteEntry> list) {
            entries.clear();
            entries.addAll(list);
            fireTableDataChanged();
        }

        RemoteEntry at(int row) {
            return entries.get(row);
        }

        @Override
        public int getRowCount() {
            return entries.size();
        }

        @Override
        public int getColumnCount() {
            return COLS.length;
        }

        @Override
        public String getColumnName(int col) {
            return COLS[col];
        }

        @Override
        public boolean isCellEditable(int row, int col) {
            return false;
        }

        @Override
        public Object getValueAt(int row, int col) {
            RemoteEntry e = entries.get(row);
            switch (col) {
                case 0:
                    return e.name;
                case 1:
                    return e.directory ? "-" : FtpSession.humanSize(e.size);
                case 2:
                    return typeOf(e.directory);
                case 3:
                    return fmtDate(e.modified);
                default:
                    return "";
            }
        }
    }

    private static final class LocalTableModel extends AbstractTableModel {
        private static final long serialVersionUID = 1L;
        private static final String[] COLS = {"Name", "Size", "Type", "Modified"};
        private final List<Path> paths = new ArrayList<>();

        void setPaths(List<Path> p) {
            paths.clear();
            paths.addAll(p);
            fireTableDataChanged();
        }

        Path at(int row) {
            return paths.get(row);
        }

        @Override
        public int getRowCount() {
            return paths.size();
        }

        @Override
        public int getColumnCount() {
            return COLS.length;
        }

        @Override
        public String getColumnName(int col) {
            return COLS[col];
        }

        @Override
        public boolean isCellEditable(int row, int col) {
            return false;
        }

        @Override
        public Object getValueAt(int row, int col) {
            Path p = paths.get(row);
            try {
                boolean dir = Files.isDirectory(p);
                switch (col) {
                    case 0:
                        return p.getFileName().toString();
                    case 1:
                        return dir ? "-" : FtpSession.humanSize(Files.size(p));
                    case 2:
                        return typeOf(dir);
                    case 3:
                        return fmtDate(new Date(Files.getLastModifiedTime(p).toMillis()));
                    default:
                        return "";
                }
            } catch (IOException e) {
                return "-";
            }
        }
    }

    static {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // fall back to default look and feel
        }
    }
}
