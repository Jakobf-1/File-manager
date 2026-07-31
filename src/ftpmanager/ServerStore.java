package ftpmanager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Persists saved (permanent) and recent server profiles to a properties
 * file in the user's home directory (~/.ftpmanager/servers.properties).
 */
public final class ServerStore {

    public static final int MAX_RECENT = 10;

    /** One server profile. {@code name} is null for recent entries. */
    public static final class Entry {
        public String name;
        public String protocol = "FTP";
        public String host;
        public int port = 21;
        public String user = "";
        public String password = "";
        public boolean tls;
        public boolean passive = true;
        public boolean separator;
    }

    private static Path file() {
        return Paths.get(System.getProperty("user.home"), ".ftpmanager", "servers.properties");
    }

    public static String filePath() {
        return file().toString();
    }

    private static Properties read() {
        Properties p = new Properties();
        Path f = file();
        if (Files.exists(f)) {
            try (InputStream in = Files.newInputStream(f)) {
                p.load(in);
            } catch (IOException ignored) {
                // unreadable file is treated as empty
            }
        }
        return p;
    }

    private static void write(Properties p) {
        try {
            Path f = file();
            Files.createDirectories(f.getParent());
            try (OutputStream out = Files.newOutputStream(f)) {
                p.store(out, "FTP Manager server profiles");
            }
        } catch (IOException ignored) {
            // nothing sensible to do if we cannot write
        }
    }

    private static void removeKeys(Properties p, String prefix) {
        List<String> keys = new ArrayList<>();
        for (String k : p.stringPropertyNames()) {
            if (k.startsWith(prefix)) {
                keys.add(k);
            }
        }
        for (String k : keys) {
            p.remove(k);
        }
    }

    private static List<Entry> readEntries(Properties p, String prefix, int count, boolean withPassword) {
        List<Entry> list = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String h = p.getProperty(prefix + i + ".host");
            if (h == null || h.isEmpty()) {
                continue;
            }
            Entry e = new Entry();
            e.name = p.getProperty(prefix + i + ".name");
            e.protocol = p.getProperty(prefix + i + ".protocol", "FTP");
            e.host = h;
            e.port = parseInt(p.getProperty(prefix + i + ".port"), 21);
            e.user = p.getProperty(prefix + i + ".user", "");
            e.password = withPassword ? p.getProperty(prefix + i + ".password", "") : "";
            e.tls = Boolean.parseBoolean(p.getProperty(prefix + i + ".tls", "false"));
            e.passive = Boolean.parseBoolean(p.getProperty(prefix + i + ".passive", "true"));
            list.add(e);
        }
        return list;
    }

    private static void writeEntries(Properties p, String prefix, List<Entry> list, boolean withPassword) {
        removeKeys(p, prefix);
        for (int i = 0; i < list.size(); i++) {
            Entry e = list.get(i);
            p.setProperty(prefix + i + ".host", e.host);
            if (e.name != null) {
                p.setProperty(prefix + i + ".name", e.name);
            }
            p.setProperty(prefix + i + ".protocol", e.protocol == null ? "FTP" : e.protocol);
            p.setProperty(prefix + i + ".port", String.valueOf(e.port));
            p.setProperty(prefix + i + ".user", e.user == null ? "" : e.user);
            if (withPassword) {
                p.setProperty(prefix + i + ".password", e.password == null ? "" : e.password);
            }
            p.setProperty(prefix + i + ".tls", String.valueOf(e.tls));
            p.setProperty(prefix + i + ".passive", String.valueOf(e.passive));
        }
    }

    public static List<Entry> loadSaved() {
        Properties p = read();
        return readEntries(p, "server.", parseInt(p.getProperty("count"), 0), true);
    }

    public static void saveSaved(List<Entry> saved) {
        Properties p = read();
        p.setProperty("count", String.valueOf(saved.size()));
        writeEntries(p, "server.", saved, true);
        write(p);
    }

    public static List<Entry> loadRecent() {
        Properties p = read();
        return readEntries(p, "recent.", parseInt(p.getProperty("recentCount"), 0), false);
    }

    public static void saveRecent(List<Entry> recent) {
        Properties p = read();
        p.setProperty("recentCount", String.valueOf(recent.size()));
        writeEntries(p, "recent.", recent, false);
        write(p);
    }

    /** Inserts a recent entry at the front, de-duplicated by host+port+user. */
    public static void addRecent(List<Entry> recent, Entry entry) {
        for (int i = 0; i < recent.size(); i++) {
            Entry e = recent.get(i);
            if (e.host.equals(entry.host) && e.port == entry.port && e.user.equals(entry.user)) {
                recent.remove(i);
                break;
            }
        }
        recent.add(0, entry);
        while (recent.size() > MAX_RECENT) {
            recent.remove(recent.size() - 1);
        }
    }

    private static int parseInt(String s, int def) {
        if (s == null) {
            return def;
        }
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private ServerStore() {
    }
}
