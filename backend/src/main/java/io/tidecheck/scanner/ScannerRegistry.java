package io.tidecheck.scanner;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@ApplicationScoped
public class ScannerRegistry {

    private final Map<String, Scanner> scanners;

    @Inject
    public ScannerRegistry(@Any Instance<Scanner> scanners) {
        Map<String, Scanner> resolved = new HashMap<>();
        for (Scanner scanner : scanners) {
            resolved.put(scanner.name(), scanner);
        }
        this.scanners = Map.copyOf(resolved);
    }

    public Optional<Scanner> get(String name) {
        return Optional.ofNullable(scanners.get(name));
    }

    public List<String> names() {
        return List.copyOf(scanners.keySet());
    }
}
