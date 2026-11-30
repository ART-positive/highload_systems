package ru.itmo.courses.file.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.core.io.buffer.*;
import org.springframework.http.*;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import ru.itmo.courses.file.application.FileService;
import ru.itmo.courses.file.domain.*;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.*;

@RestController
@RequestMapping("/api/v1/files")
@RequiredArgsConstructor
public class FileController {
    private final FileService service;

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public Mono<ResponseEntity<FileMetadata>> upload(
            @AuthenticationPrincipal Jwt jwt, @RequestPart("file") FilePart file) {
        return DataBufferUtils.join(file.content(), FileService.MAX_SIZE)
                .map(
                        buffer -> {
                            try {
                                byte[] bytes = new byte[buffer.readableByteCount()];
                                buffer.read(bytes);
                                return bytes;
                            } finally {
                                DataBufferUtils.release(buffer);
                            }
                        })
                .defaultIfEmpty(new byte[0])
                .flatMap(
                        bytes ->
                                Mono.fromCallable(
                                                () ->
                                                        service.upload(
                                                                Long.parseLong(jwt.getSubject()),
                                                                file.filename(),
                                                                bytes))
                                        .subscribeOn(Schedulers.boundedElastic()))
                .map(
                        metadata ->
                                ResponseEntity.created(URI.create("/api/v1/files/" + metadata.id()))
                                        .body(metadata));
    }

    @GetMapping
    public Mono<List<FileMetadata>> list(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return Mono.fromCallable(() -> service.list(Long.parseLong(jwt.getSubject()), page, size))
                .subscribeOn(Schedulers.boundedElastic());
    }

    @GetMapping("/{id}")
    public Mono<ResponseEntity<byte[]>> download(
            @AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return Mono.fromCallable(() -> service.download(id, Long.parseLong(jwt.getSubject())))
                .subscribeOn(Schedulers.boundedElastic())
                .map(
                        file ->
                                ResponseEntity.ok()
                                        .contentType(MediaType.APPLICATION_OCTET_STREAM)
                                        .contentLength(file.content().length)
                                        .header(
                                                HttpHeaders.CONTENT_DISPOSITION,
                                                ContentDisposition.attachment()
                                                        .filename(
                                                                file.metadata().filename(),
                                                                StandardCharsets.UTF_8)
                                                        .build()
                                                        .toString())
                                        .body(file.content()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> delete(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return Mono.fromRunnable(() -> service.delete(id, Long.parseLong(jwt.getSubject())))
                .subscribeOn(Schedulers.boundedElastic())
                .then();
    }

    @ExceptionHandler(DataBufferLimitException.class)
    @ResponseStatus(HttpStatus.PAYLOAD_TOO_LARGE)
    public ProblemDetail tooLarge() {
        return ProblemDetail.forStatusAndDetail(
                HttpStatus.PAYLOAD_TOO_LARGE, "Максимальный размер файла — 5 МиБ");
    }
}
