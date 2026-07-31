package ftpmanager;

/** Reports transfer progress in bytes (total may be unknown = -1). */
public interface ProgressListener {
    void progress(long bytes, long total);
}
