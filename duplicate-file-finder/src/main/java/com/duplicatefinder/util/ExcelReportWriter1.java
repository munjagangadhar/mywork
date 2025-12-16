package com.duplicatefinder.util;

import com.duplicatefinder.service.DuplicateProcessorService.DuplicateRecord;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;

public class ExcelReportWriter1 {

    public static void write(
            List<DuplicateRecord> records,
            long totalFiles,
            long duplicateCount,
            long totalSize,
            long duplicateSize,
            boolean dryRun,
            long start,
            long end
    ) throws Exception {

        Files.createDirectories(Path.of("reports"));
        Workbook wb = new XSSFWorkbook();

        summarySheet(wb, totalFiles, duplicateCount, totalSize, duplicateSize, dryRun, start, end);
        detailSheet(wb, records);
        top10Sheet(wb, records);

        try (FileOutputStream out = new FileOutputStream("reports/duplicate_report.xlsx")) {
            wb.write(out);
        }
        wb.close();
    }

    private static void summarySheet(Workbook wb, long totalFiles, long dupCount,
                                     long totalSize, long dupSize, boolean dryRun,
                                     long start, long end) {

        Sheet s = wb.createSheet("SUMMARY");
        String[][] data = {
                {"Total files scanned", String.valueOf(totalFiles)},
                {"Duplicate files", String.valueOf(dupCount)},
                {"Total size (MB)", String.valueOf(totalSize / 1024 / 1024)},
                {"Duplicate size (MB)", String.valueOf(dupSize / 1024 / 1024)},
                {"Space saved (MB)", dryRun ? "0" : String.valueOf(dupSize / 1024 / 1024)},
                {"Dry run", String.valueOf(dryRun)},
                {"Time taken (sec)", String.valueOf((end - start) / 1000)}
        };

        for (int i = 0; i < data.length; i++) {
            Row r = s.createRow(i);
            r.createCell(0).setCellValue(data[i][0]);
            r.createCell(1).setCellValue(data[i][1]);
        }
    }

    private static void detailSheet(Workbook wb, List<DuplicateRecord> records) {
        Sheet s = wb.createSheet("DUPLICATES");
        Row h = s.createRow(0);
        h.createCell(0).setCellValue("Original");
        h.createCell(1).setCellValue("Duplicate");
        h.createCell(2).setCellValue("Size (MB)");

        int row = 1;
        for (DuplicateRecord r : records) {
            Row rr = s.createRow(row++);
            rr.createCell(0).setCellValue(r.original());
            rr.createCell(1).setCellValue(r.duplicate());
            rr.createCell(2).setCellValue(r.size() / 1024 / 1024);
        }
    }

    private static void top10Sheet(Workbook wb, List<DuplicateRecord> records) {
        Sheet s = wb.createSheet("TOP_10_DUPLICATES");
        records.stream()
                .sorted(Comparator.comparingLong(DuplicateRecord::size).reversed())
                .limit(10)
                .forEachOrdered(r -> {
                    int row = s.getLastRowNum() + 1;
                    Row rr = s.createRow(row);
                    rr.createCell(0).setCellValue(r.original());
                    rr.createCell(1).setCellValue(r.duplicate());
                    rr.createCell(2).setCellValue(r.size() / 1024 / 1024);
                });
    }
}
