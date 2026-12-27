# Libraries the Android emulator needs. The SDK is mounted, not included.
FROM debian:trixie-slim
RUN apt-get update \
    && apt-get install -y --no-install-recommends \
        ca-certificates libasound2t64 libc++1 libdbus-1-3 libdrm2 libegl1 libexpat1 libfontconfig1 libgbm1 libgl1 \
        libglib2.0-0t64 libice6 libnspr4 libnss3 libpulse0 libsm6 libx11-6 libx11-xcb1 libxcb-cursor0 libxcb1 \
        libxcomposite1 libxcursor1 libxdamage1 libxext6 libxfixes3 libxi6 libxkbcommon0 libxkbfile1 libxrandr2 \
        libxrender1 libxtst6 procps \
    && rm -rf /var/lib/apt/lists/*
