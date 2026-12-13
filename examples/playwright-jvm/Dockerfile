FROM eclipse-temurin:21-jre-noble

ENV PLAYWRIGHT_BROWSERS_PATH=/opt/chromium
WORKDIR /opt/skrape
COPY build/install/playwright-jvm/ ./

RUN apt-get update \
    && apt-get install -y --no-install-recommends libatomic1 \
    && java -cp 'lib/*' com.microsoft.playwright.CLI install --with-deps --only-shell chromium \
    && chmod -R a+rX /opt/chromium \
    && rm -rf /var/lib/apt/lists/* \
    && useradd --create-home --uid 10001 skrape

USER skrape
ENV PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1
ENTRYPOINT ["/opt/skrape/bin/playwright-jvm"]
