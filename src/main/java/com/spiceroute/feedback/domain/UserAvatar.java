package com.spiceroute.feedback.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "user_avatars")
public class UserAvatar {
    @Id
    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "avatar_data", nullable = false, columnDefinition = "BYTEA")
    private byte[] data;

    @Column(name = "avatar_mime_type", nullable = false, length = 100)
    private String mimeType;

    @Column(name = "avatar_filename", nullable = false, length = 255)
    private String filename;

    @Column(name = "avatar_size", nullable = false)
    private Long size;

    protected UserAvatar() {}

    public UserAvatar(UUID userId) {
        this.userId = userId;
    }

    public UUID getUserId() { return userId; }
    public byte[] getData() { return data; }
    public void setData(byte[] data) { this.data = data; }
    public String getMimeType() { return mimeType; }
    public void setMimeType(String mimeType) { this.mimeType = mimeType; }
    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }
    public Long getSize() { return size; }
    public void setSize(Long size) { this.size = size; }
}
