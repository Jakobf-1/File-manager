package ftpmanager;

import java.util.Date;

/** A single remote file or directory as returned by a directory listing. */
public final class RemoteEntry {

    public final String name;
    public final boolean directory;
    public final long size;
    public final Date modified;

    public RemoteEntry(String name, boolean directory, long size, Date modified) {
        this.name = name;
        this.directory = directory;
        this.size = size;
        this.modified = modified;
    }
}
