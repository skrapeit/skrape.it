# Build with a reviewed base pinned by digest. No shell, package installation or credential inputs.
FROM ubuntu@sha256:b70dd3c4c01054b2d52f59986b17a9b070612a0a8eee1bc8a8dde885bd120e18
COPY payload/ /opt/skrape/
USER 65534:65534
WORKDIR /tmp
ENTRYPOINT ["/opt/skrape/skrape"]
