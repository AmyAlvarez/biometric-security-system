"""File locks shared by the local dashboard, enrollment, and recognition processes."""

from contextlib import contextmanager

# The OS releases the lock when the file handle closes. Both versions leave the file in place.
try:
    import fcntl
except ImportError:  # Windows
    import msvcrt

    @contextmanager
    def local_lock(path, *, blocking=True):
        with path.open("a+b") as handle:
            # On Windows, every caller locks the same byte at the start of the file.
            handle.seek(0)
            msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK if blocking else msvcrt.LK_NBLCK, 1)
            yield
else:
    @contextmanager
    def local_lock(path, *, blocking=True):
        with path.open("a+b") as handle:
            # Nonblocking callers can check whether the lock is busy without waiting.
            mode = fcntl.LOCK_EX if blocking else fcntl.LOCK_EX | fcntl.LOCK_NB
            fcntl.flock(handle, mode)
            yield
