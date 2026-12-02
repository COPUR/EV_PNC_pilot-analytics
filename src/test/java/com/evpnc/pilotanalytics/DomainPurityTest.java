package com.evpnc.pilotanalytics;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class DomainPurityTest {

    @Test
    void domainPackageHasZeroSpringOrJacksonImports() throws IOException {
        Path root = Path.of(System.getProperty("pilot.root", ".")).toAbsolutePath().normalize();
        Path domainDir = root.resolve("src/main/java/com/evpnc/pilotanalytics/domain");
        assertTrue(Files.isDirectory(domainDir), "missing domain directory: " + domainDir);
        List<Path> files;
        try (Stream<Path> s = Files.walk(domainDir)) {
            files = s.filter(p -> p.toString().endsWith(".java")).toList();
        }
        assertFalse(files.isEmpty(), "expected Java files in domain package");
        for (Path f : files) {
            String src = Files.readString(f);
            assertFalse(src.contains("org.springframework"), f + " leaked Spring import");
            assertFalse(src.contains("tools.jackson"), f + " leaked Jackson import");
            assertFalse(src.contains("com.fasterxml.jackson"), f + " leaked Jackson import");
        }
    }
}
