# Build-omgeving voor de Android-app en de Kotlin-analysekern (alles via de commandoregel, geen Android Studio nodig).
# Gebruik: zie android/compose.yaml en de README.
FROM eclipse-temurin:21-jdk-noble

ARG CMDLINE_TOOLS=16111833
ARG ANDROID_PLATFORM=android-37.1
ARG BUILD_TOOLS=37.0.0
ARG UID=1000

ENV ANDROID_HOME=/opt/android-sdk \
    ANDROID_SDK_ROOT=/opt/android-sdk \
    GRADLE_USER_HOME=/home/dev/.gradle

RUN apt-get update && apt-get install -y --no-install-recommends unzip curl ca-certificates git \
    && rm -rf /var/lib/apt/lists/*

# gebruiker met dezelfde uid als de host, zodat bestanden in de gemounte map niet van root zijn
RUN (id ubuntu >/dev/null 2>&1 && userdel -r ubuntu || true) \
    && useradd -m -u ${UID} -s /bin/bash dev \
    && mkdir -p ${ANDROID_HOME} /home/dev/.gradle /home/dev/.android /home/dev/.konan && chown -R dev:dev ${ANDROID_HOME} /home/dev
USER dev

RUN curl -fsSL -o /tmp/cmdline-tools.zip https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS}_latest.zip \
    && mkdir -p ${ANDROID_HOME}/cmdline-tools \
    && unzip -q /tmp/cmdline-tools.zip -d ${ANDROID_HOME}/cmdline-tools \
    && mv ${ANDROID_HOME}/cmdline-tools/cmdline-tools ${ANDROID_HOME}/cmdline-tools/latest \
    && rm /tmp/cmdline-tools.zip

ENV PATH="${PATH}:${ANDROID_HOME}/cmdline-tools/latest/bin"
RUN yes | sdkmanager --licenses >/dev/null \
    && sdkmanager "platforms;${ANDROID_PLATFORM}" "build-tools;${BUILD_TOOLS}" "platform-tools"

WORKDIR /workspace
