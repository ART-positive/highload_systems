package ru.itmo.courses.common;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Test;

import java.nio.file.*;
import java.util.*;

class ArchitectureTest {
    @Test
    void businessLayersDoNotDependOnFrameworkAdapters() throws Exception {
        var violations = new ArrayList<String>();
        int checked = 0;
        for (String module :
                List.of(
                        "common",
                        "messaging",
                        "services/user-service",
                        "services/course-service",
                        "services/file-service",
                        "services/notification-service")) {
            Path root = Path.of("..", module, "src/main/java");
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                    String path = file.toString().replace('\\', '/');
                    if (!path.matches(".*/(application|domain|model|service|repository)/.*"))
                        continue;
                    checked++;
                    for (String line : Files.readAllLines(file)) {
                        if (line.matches(
                                ".*(?:import"
                                    + " |@)(?:org\\.springframework|jakarta\\.persistence|org\\.apache\\.kafka|feign\\.|io\\.r2dbc|java\\.sql).*"))
                            violations.add(file + ": " + line);
                    }
                }
            }
        }
        assertThat(checked).isGreaterThan(20);
        assertThat(violations).isEmpty();
    }
}
