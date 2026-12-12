"""Sliding-window rate limiter to throttle repeated PIN/pairing failures."""

from __future__ import annotations

from collections import defaultdict, deque
import time

from fastapi import HTTPException


class SlidingWindowRateLimiter:
    """Tracks per-key request timestamps inside a sliding time window."""

    def __init__(self, max_attempts: int = 15, window_sec: float = 60.0) -> None:
        self.max_attempts = max_attempts
        self.window_sec = window_sec
        self._events: dict[str, deque[float]] = defaultdict(deque)

    def check(self, key: str) -> None:
        now = time.monotonic()
        bucket = self._events[key]
        cutoff = now - self.window_sec
        while bucket and bucket[0] < cutoff:
            bucket.popleft()
        if len(bucket) >= self.max_attempts:
            raise HTTPException(
                status_code=429,
                detail="Too many failed authentication attempts. Please wait a minute and try again.",
            )

    def record_failure(self, key: str) -> None:
        now = time.monotonic()
        bucket = self._events[key]
        bucket.append(now)

    def reset(self, key: str) -> None:
        self._events.pop(key, None)
