
package com.duplicatefinder.service;

import org.springframework.stereotype.Service;
import java.nio.file.*;
import java.util.List;

@Service
public class FileScannerService {
    public List<Path> scan(Path root) throws Exception {
        return Files.walk(root).filter(Files::isRegularFile).toList();
    }
}
