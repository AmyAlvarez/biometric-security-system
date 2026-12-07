"""Settings the backend needs at import time, so tests run without a .env file or MySQL."""

import os

os.environ.setdefault("DB_USER", "test")
os.environ.setdefault("DB_PASSWORD", "test")
os.environ.setdefault("PI_API_KEY", "test-key")
