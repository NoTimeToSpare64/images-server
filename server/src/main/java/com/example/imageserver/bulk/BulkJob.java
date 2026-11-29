package com.example.imageserver.bulk;

import com.example.imageserver.bulk.BulkUploadDtos.BulkJobResponse;
import com.example.imageserver.bulk.BulkUploadDtos.FileResult;
import com.example.imageserver.bulk.BulkUploadDtos.JobStatus;
import com.example.imageserver.bulk.BulkUploadDtos.ResultStatus;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Progress of a single bulk upload. Updated by the processing thread and
 * read by GET requests; all access is therefore synchronized.
 */
final class BulkJob {

    private final UUID id = UUID.randomUUID();
    private final String filename;
    private final int total;
    private final Instant createdAt = Instant.now();

    private JobStatus status = JobStatus.QUEUED;
    private int processed;
    private int created;
    private int duplicates;
    private int skipped;
    private int failed;
    private String currentFile;
    private final List<FileResult> problems = new ArrayList<>();
    private String error;
    private Instant startedAt;
    private Instant finishedAt;
    private volatile boolean cancelRequested;

    BulkJob(String filename, int total) {
        this.filename = filename;
        this.total = total;
    }

    UUID id() {
        return id;
    }

    synchronized void started() {
        status = JobStatus.RUNNING;
        startedAt = Instant.now();
    }

    synchronized void processing(String file) {
        currentFile = file;
    }

    synchronized void add(FileResult result) {
        processed++;
        switch (result.status()) {
            case CREATED -> created++;
            case DUPLICATE -> duplicates++;
            case SKIPPED -> skipped++;
            case FAILED -> failed++;
        }
        if (result.status() != ResultStatus.CREATED) {
            problems.add(result);
        }
    }

    synchronized void finish(JobStatus finalStatus, String errorMessage) {
        status = finalStatus;
        error = errorMessage;
        currentFile = null;
        finishedAt = Instant.now();
    }

    /** Asks processing to stop after the current file. */
    synchronized void cancel() {
        if (status == JobStatus.QUEUED) {
            finish(JobStatus.CANCELLED, null);
        }
        cancelRequested = true;
    }

    boolean cancelRequested() {
        return cancelRequested;
    }

    synchronized boolean finished() {
        return status.finished();
    }

    synchronized Instant finishedAt() {
        return finishedAt;
    }

    synchronized BulkJobResponse snapshot() {
        return new BulkJobResponse(id, status, filename, total, processed, created, duplicates, skipped, failed,
                currentFile, List.copyOf(problems), error, createdAt, startedAt, finishedAt);
    }
}
