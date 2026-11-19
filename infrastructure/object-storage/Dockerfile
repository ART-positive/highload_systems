FROM golang:1.24.8-alpine AS build
ARG MINIO_VERSION=RELEASE.2025-10-15T17-29-55Z
RUN apk add --no-cache git
RUN GOBIN=/out CGO_ENABLED=0 GOMAXPROCS=2 GOFLAGS=-p=2 go install github.com/minio/minio@${MINIO_VERSION} \
    && rm -rf /go/pkg/mod /root/.cache/go-build

FROM alpine:3.22
RUN apk add --no-cache ca-certificates curl \
    && addgroup -g 1000 storage && adduser -D -u 1000 -G storage storage \
    && mkdir /data && chown storage:storage /data
COPY --from=build /out/minio /usr/local/bin/minio
USER storage
EXPOSE 9000 9001
ENTRYPOINT ["minio"]
CMD ["server", "/data", "--console-address", ":9001"]
