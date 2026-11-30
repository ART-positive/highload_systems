package ru.itmo.courses.file.adapter;

import lombok.RequiredArgsConstructor;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.SQLException;
import java.util.UUID;

@RequiredArgsConstructor
public class V2__MoveFileContentToS3 extends BaseJavaMigration {
    private final S3FileContentStore objects;

    @Override
    public void migrate(Context context) throws SQLException {
        var connection = context.getConnection();
        try (var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE stored_file ADD COLUMN size INT");
            statement.execute("UPDATE stored_file SET size=octet_length(content)");
            statement.execute("ALTER TABLE stored_file ALTER COLUMN size SET NOT NULL");
            statement.execute(
                    "ALTER TABLE stored_file ADD CONSTRAINT stored_file_size CHECK(size BETWEEN 0"
                        + " AND 5242880)");
            statement.execute(
                    "CREATE TABLE file_object_deletion(file_id UUID PRIMARY KEY,created_at"
                        + " TIMESTAMPTZ NOT NULL DEFAULT now())");
        }
        try (var statement =
                connection.prepareStatement("SELECT id,content FROM stored_file ORDER BY id")) {
            statement.setFetchSize(1);
            try (var rows = statement.executeQuery()) {
                while (rows.next())
                    objects.save(rows.getObject("id", UUID.class), rows.getBytes("content"));
            }
        }
        try (var statement = connection.createStatement()) {
            statement.execute("ALTER TABLE stored_file DROP COLUMN content");
        }
    }
}
