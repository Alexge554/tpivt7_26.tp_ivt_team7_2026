package ru.ssau.autoreview.entity;

import java.util.UUID;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.ToString;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import ru.ssau.autoreview.entity.enums.AnalysisFileStatus;
import ru.ssau.autoreview.entity.enums.FileSkipReason;
import ru.ssau.autoreview.entity.enums.Platform;

@Data
@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor
@Table(name = "analysis_files", uniqueConstraints = @UniqueConstraint(name = "uk_analysis_files_analysis_path", columnNames = {
        "analysis_id", "path" }
    )
)
public class AnalysisFile {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @NotNull(message = "Анализ обязателен")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "analysis_id", nullable = false)
    @ToString.Exclude
    private Analysis analysis;

    @NotBlank(message = "Путь файла обязателен")
    @Size(max = 1024)
    @Column(name = "path", nullable = false, length = 1024)
    private String path;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform", length = 10)
    private Platform platform;

    @PositiveOrZero
    @Column(name = "size_bytes", nullable = false)
    private long sizeBytes;

    @NotNull(message = "Статус файла обязателен")
    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 8)
    private AnalysisFileStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "skip_reason", length = 20)
    private FileSkipReason skipReason;

    @Pattern(regexp = "[0-9a-f]{64}")
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "sha256", columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "storage_key", columnDefinition = "text")
    private String storageKey;


    @Override
    public final boolean equals(Object other) {
        return EntityIdentity.equals(this, other, AnalysisFile.class, AnalysisFile::getId);
    }

    @Override
    public final int hashCode() {
        return EntityIdentity.hashCode(this);
    }

}
