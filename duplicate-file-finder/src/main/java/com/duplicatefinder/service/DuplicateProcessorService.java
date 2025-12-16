package com.duplicatefinder.service;

import com.duplicatefinder.util.ExcelReportWriter;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class DuplicateProcessorService {

    private static final Logger log = LoggerFactory.getLogger(DuplicateProcessorService.class);

    @Value("${app.input-folder}")
    private String inputFolder;

    @Value("${app.duplicate-folder}")
    private String duplicateFolder;

    @Value("${app.thread-count:4}")
    private int threadCount;

    @Value("${app.dry-run:false}")
    private boolean dryRun;

    @Value("${app.folder-priority:}")
    private List<String> folderPriority;

    @Value("${app.delete-empty-folders:true}")
    private boolean deleteEmptyFolders;

    private final Map<String, List<Path>> hashMap = new ConcurrentHashMap<>();
    private final List<DuplicateRecord> duplicateRecords = new CopyOnWriteArrayList<>();

    private final AtomicLong totalSize = new AtomicLong();
    private final AtomicLong duplicateSize = new AtomicLong();
    private long totalFiles = 0;

    @PostConstruct
    public void start() {
        process();
    }

    public void process() {
        long start = System.currentTimeMillis();
        log.info("Starting duplicate scan...");
        log.info("Dry run mode: {}", dryRun);

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        try {
            List<Path> files = Files.walk(Paths.get(inputFolder))
                    .filter(Files::isRegularFile)
                    .toList();

            totalFiles = files.size();
            log.info("Total files found: {}", totalFiles);

            AtomicLong processed = new AtomicLong();

            for (Path file : files) {
                executor.submit(() -> {
                    try {
                        long size = Files.size(file);
                        totalSize.addAndGet(size);

                        String hash = hash(file);
                        hashMap.computeIfAbsent(hash, k -> new CopyOnWriteArrayList<>()).add(file);

                        long done = processed.incrementAndGet();
                        if (done % Math.max(1, totalFiles / 10) == 0) {
                            log.info("Progress: {}%", (done * 100) / totalFiles);
                        }
                    } catch (Exception e) {
                        log.error("Error processing {}", file, e);
                    }
                });
            }

            executor.shutdown();
            executor.awaitTermination(1, TimeUnit.HOURS);

            handleDuplicates();

            if (deleteEmptyFolders && !dryRun) {
                deleteEmptyDirs(Paths.get(inputFolder));
            }

            ExcelReportWriter.write(
                    duplicateRecords,
                    totalFiles,
                    duplicateRecords.size(),
                    totalSize.get(),
                    duplicateSize.get(),
                    dryRun,
                    start,
                    System.currentTimeMillis()
            );

            logSummary(start);

        } catch (Exception e) {
            log.error("Fatal error", e);
        }
    }

    // 🔥 PRIORITY LOGIC
    private void handleDuplicates() throws Exception {
        Files.createDirectories(Paths.get(duplicateFolder));

        for (List<Path> group : hashMap.values()) {
            if (group.size() <= 1) continue;

            Path original = chooseOriginal(group);

            for (Path file : group) {
                if (file.equals(original)) continue;

                long size = Files.size(file);
                duplicateSize.addAndGet(size);

                duplicateRecords.add(new DuplicateRecord(
                        original.toString(),
                        file.toString(),
                        size
                ));

                if (!dryRun) {
                    Path target = Paths.get(duplicateFolder, file.getFileName().toString());
                    Files.move(file, target, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    // ⭐ Chooses file based on folder priority or oldest
    private Path chooseOriginal(List<Path> files) {
        for (String priority : folderPriority) {
            for (Path file : files) {
                if (file.toString().contains(File.separator + priority + File.separator)) {
                    return file;
                }
            }
        }
        return files.stream()
                .min(Comparator.comparingLong(f -> f.toFile().lastModified()))
                .orElse(files.get(0));
    }

    // 🧹 DELETE EMPTY FOLDERS
    private void deleteEmptyDirs(Path root) throws Exception {
        Files.walk(root)
                .sorted(Comparator.reverseOrder())
                .filter(Files::isDirectory)
                .forEach(dir -> {
                    try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
                        if (!ds.iterator().hasNext()) {
                            Files.delete(dir);
                            log.info("Deleted empty folder: {}", dir);
                        }
                    } catch (Exception ignored) {}
                });
    }

    private void logSummary(long start) {
        log.info("========== SUMMARY ==========");
        log.info("Total files scanned : {}", totalFiles);
        log.info("Duplicate files     : {}", duplicateRecords.size());
        log.info("Duplicate size (MB) : {}", duplicateSize.get() / (1024 * 1024));
        log.info("Space saved (MB)    : {}", dryRun ? 0 : duplicateSize.get() / (1024 * 1024));
        log.info("Time taken (sec)    : {}", (System.currentTimeMillis() - start) / 1000);
        log.info("=============================");
    }

    private String hash(Path file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream is = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) {
                md.update(buf, 0, r);
            }
        }
        return Base64.getEncoder().encodeToString(md.digest());
    }

    public record DuplicateRecord(String original, String duplicate, long size) {}
}
