package ru.itmo.courses.file.adapter;

import lombok.RequiredArgsConstructor;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import ru.itmo.courses.file.application.FileStore;
import ru.itmo.courses.file.domain.*;

import java.sql.*;
import java.util.*;

@Repository
@RequiredArgsConstructor
public class JdbcFileStore implements FileStore {
    private final JdbcTemplate jdbc;

    private FileMetadata metadata(ResultSet rs) throws SQLException {
        return new FileMetadata(
                rs.getObject("id", UUID.class),
                rs.getLong("owner_id"),
                rs.getString("filename"),
                rs.getString("content_type"),
                rs.getInt("size"),
                rs.getTimestamp("created_at").toInstant());
    }

    @Override
    public void save(StoredFile file) {
        var m = file.metadata();
        jdbc.update(
                "INSERT INTO stored_file(id,owner_id,filename,content_type,content,created_at)"
                        + " VALUES(?,?,?,?,?,?)",
                m.id(),
                m.ownerId(),
                m.filename(),
                m.contentType(),
                file.content(),
                Timestamp.from(m.createdAt()));
    }

    @Override
    public Optional<StoredFile> find(UUID id) {
        return jdbc
                .query(
                        "SELECT *,octet_length(content) AS size FROM stored_file WHERE id=?",
                        (rs, i) -> new StoredFile(metadata(rs), rs.getBytes("content")),
                        id)
                .stream()
                .findFirst();
    }

    @Override
    public List<FileMetadata> list(long ownerId, long offset, int size) {
        return jdbc.query(
                "SELECT id,owner_id,filename,content_type,created_at,octet_length(content) AS size"
                        + " FROM stored_file WHERE owner_id=? ORDER BY created_at DESC,id LIMIT ?"
                        + " OFFSET ?",
                (rs, i) -> metadata(rs),
                ownerId,
                size,
                offset);
    }

    @Override
    public boolean delete(UUID id, long ownerId) {
        return jdbc.update("DELETE FROM stored_file WHERE id=? AND owner_id=?", id, ownerId) > 0;
    }
}
