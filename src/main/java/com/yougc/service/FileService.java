package com.yougc.service;

import com.yougc.config.AntivirusProperties;
import com.yougc.dto.FileDtos.FileView;
import com.yougc.dto.PageResponse;
import com.yougc.mapper.FileMapper;
import com.yougc.entity.StoredFile;
import com.yougc.enums.FilePurpose;
import com.yougc.enums.FileScanStatus;
import com.yougc.event.FileEvents.FileCleanedEvent;
import com.yougc.event.FileEvents.FileInfectedEvent;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.repository.StoredFileRepository;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.InputStream;
import java.time.Clock;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Registre des fichiers (table {@code files}) et analyse antivirus asynchrone. Un fichier est téléchargeable et
 * validable seulement s'il est CLEAN ; un fichier infecté est supprimé du stockage et son propriétaire prévenu.
 */
@Service
public class FileService {

    private static final Logger log = LoggerFactory.getLogger(FileService.class);

    private final StoredFileRepository files;
    private final AuditService audit;
    private final StorageService storage;
    private final VirusScanner scanner;
    private final AntivirusProperties props;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final MeterRegistry metrics;
    private final FileMapper mapper;
    private final Clock clock;

    public FileService(StoredFileRepository files, AuditService audit, StorageService storage, VirusScanner scanner, AntivirusProperties props,
                       ApplicationEventPublisher events, TransactionTemplate tx, MeterRegistry metrics, FileMapper mapper, Clock clock) {
        this.files = files;
        this.audit = audit;
        this.storage = storage;
        this.scanner = scanner;
        this.props = props;
        this.events = events;
        this.tx = tx;
        this.metrics = metrics;
        this.mapper = mapper;
        this.clock = clock;
    }

    // ------------------------------------------------------------------ enregistrement et lecture

    /** Enregistre un fichier déposé. Sans antivirus configuré (développement), il est directement CLEAN. */
    @Transactional
    public StoredFile register(UUID ownerUserId, String storageKey, String mimeType, long sizeBytes, FilePurpose purpose) {
        return files.findByStorageKey(storageKey).orElseGet(() -> files.save(props.enabled()
                ? new StoredFile(ownerUserId, storageKey, mimeType, sizeBytes, purpose, FileScanStatus.PENDING, null, null)
                : new StoredFile(ownerUserId, storageKey, mimeType, sizeBytes, purpose, FileScanStatus.CLEAN, "SCAN_DISABLED", clock.instant())));
    }

    /**
     * Statut de chaque clé, en une requête. Une clé inconnue est traitée comme PENDING : un fichier non enregistré n'est
     * jamais servi (échec fermé).
     */
    @Transactional(readOnly = true)
    public Map<String, FileScanStatus> statuses(Collection<String> storageKeys) {
        Map<String, FileScanStatus> out = new HashMap<>();
        if (storageKeys.isEmpty()) {
            return out;
        }
        files.findByStorageKeyIn(storageKeys).forEach(f -> out.put(f.getStorageKey(), f.getScanStatus()));
        storageKeys.forEach(k -> out.putIfAbsent(k, FileScanStatus.PENDING));
        return out;
    }

    /** URL de téléchargement pré-signée si le fichier est sain, sinon {@code null}. */
    public String downloadUrl(String storageKey, FileScanStatus status) {
        return status == FileScanStatus.CLEAN ? storage.presignDownload(storageKey) : null;
    }

    /** Refuse la validation tant qu'un fichier n'est pas sain : 422 s'il est infecté, 409 s'il n'est pas encore analysé. */
    @Transactional(readOnly = true)
    public void requireClean(Collection<String> storageKeys) {
        Map<String, FileScanStatus> statuses = statuses(storageKeys);
        if (statuses.containsValue(FileScanStatus.INFECTED)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "FILE_INFECTED",
                    "A file was blocked by the antivirus scan: ask for a revision so the creator uploads a clean version");
        }
        if (statuses.values().stream().anyMatch(s -> s != FileScanStatus.CLEAN)) {
            throw new ConflictException("FILE_NOT_SCANNED", "The antivirus scan of a file is not finished yet: try again in a moment");
        }
    }

    // ------------------------------------------------------------------ analyse antivirus (job)

    /**
     * Analyse un lot de fichiers en attente. L'analyse (réseau, parfois longue) se fait HORS transaction ; chaque résultat
     * est ensuite enregistré dans sa propre transaction. Si clamd est injoignable, le lot s'arrête sans compter d'échec.
     *
     * @return nombre de fichiers dont l'analyse a abouti
     */
    public int scanPending() {
        if (!props.enabled()) {
            return 0;
        }
        List<UUID> ids = tx.execute(s -> files.findByScanStatusOrderByCreatedAtAsc(FileScanStatus.PENDING,
                PageRequest.of(0, props.batchSize())).stream().map(StoredFile::getId).toList());
        int done = 0;
        for (UUID id : ids == null ? List.<UUID>of() : ids) {
            try {
                done += scanOne(id) ? 1 : 0;
            } catch (VirusScanner.ScannerUnavailableException e) {
                metrics.counter("yougc.files.scan", "result", "unavailable").increment();
                log.warn("Antivirus unavailable, scan postponed: {}", e.getMessage());
                break;
            }
        }
        return done;
    }

    private boolean scanOne(UUID id) {
        String key = tx.execute(s -> files.findById(id).filter(f -> f.getScanStatus() == FileScanStatus.PENDING)
                .map(StoredFile::getStorageKey).orElse(null));
        if (key == null) {
            return false;
        }
        VirusScanner.ScanResult result;
        try (InputStream in = storage.open(key)) {
            result = scanner.scan(in);
        } catch (VirusScanner.ScannerUnavailableException e) {
            throw e;
        } catch (Exception e) {
            tx.executeWithoutResult(s -> failure(id, e.getMessage()));
            return false;
        }
        tx.executeWithoutResult(s -> apply(id, result));
        return true;
    }

    private void failure(UUID id, String reason) {
        files.findById(id).ifPresent(f -> {
            f.recordFailure(reason, props.maxAttempts(), clock.instant());
            metrics.counter("yougc.files.scan", "result", f.getScanStatus() == FileScanStatus.ERROR ? "error" : "retry").increment();
            if (f.getScanStatus() == FileScanStatus.ERROR) {
                log.error("ALERT file {} could not be scanned after {} attempts: {}", f.getId(), f.getScanAttempts(), reason);
            }
        });
    }

    private void apply(UUID id, VirusScanner.ScanResult result) {
        StoredFile f = files.findById(id).orElse(null);
        if (f == null || f.getScanStatus() != FileScanStatus.PENDING) {
            return;
        }
        if (result.clean()) {
            f.recordScan(FileScanStatus.CLEAN, null, clock.instant());
            metrics.counter("yougc.files.scan", "result", "clean").increment();
            events.publishEvent(new FileCleanedEvent(f.getId(), f.getOwnerId(), f.getStorageKey(), f.getPurpose()));
            return;
        }
        f.recordScan(FileScanStatus.INFECTED, result.signature(), clock.instant());
        storage.delete(f.getStorageKey()); // l'objet infecté ne reste jamais en stockage
        metrics.counter("yougc.files.scan", "result", "infected").increment();
        log.warn("Infected file {} ({}) removed: {}", f.getId(), f.getPurpose(), result.signature());
        events.publishEvent(new FileInfectedEvent(f.getId(), f.getOwnerId(), f.getStorageKey(), f.getPurpose(), result.signature()));
    }

    // ------------------------------------------------------------------ administration

    @Transactional(readOnly = true)
    public PageResponse<FileView> list(FileScanStatus status, Pageable pageable) {
        Page<StoredFile> page = status == null ? files.findAll(pageable) : files.findByScanStatus(status, pageable);
        return PageResponse.from(page, mapper::toView);
    }

    /** Relance l'analyse d'un fichier en ERROR (l'objet doit toujours exister dans le stockage). */
    @Transactional
    public FileView rescan(UUID actorId, UUID fileId) {
        StoredFile f = files.findById(fileId).orElseThrow(() -> new ResourceNotFoundException("file", fileId));
        if (f.getScanStatus() != FileScanStatus.ERROR) {
            throw new ConflictException("FILE_NOT_IN_ERROR", "Only a file whose scan failed (ERROR) can be rescanned; this one is " + f.getScanStatus());
        }
        f.requeue();
        audit.record(actorId, "FILE_RESCAN", "file", fileId, Map.of("scanStatus", "ERROR"), Map.of("scanStatus", "PENDING"));
        return mapper.toView(f);
    }
}
