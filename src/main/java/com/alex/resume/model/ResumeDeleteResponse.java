package com.alex.resume.model;

public class ResumeDeleteResponse {

    private long deletedCount;

    public ResumeDeleteResponse() {
    }

    public ResumeDeleteResponse(long deletedCount) {
        this.deletedCount = deletedCount;
    }

    public long getDeletedCount() {
        return deletedCount;
    }

    public void setDeletedCount(long deletedCount) {
        this.deletedCount = deletedCount;
    }
}
