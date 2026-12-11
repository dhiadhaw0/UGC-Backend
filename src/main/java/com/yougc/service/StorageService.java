package com.yougc.service;

import com.yougc.config.StorageProperties;

import com.yougc.enums.MediaType;
import com.yougc.exception.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.io.InputStream;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Accès au stockage objet : URLs pré-signées (upload direct depuis l'app, aucun fichier lourd dans le backend),
 * contrôle du type MIME et de la taille avant signature, vérification de l'objet après upload.
 */
@Service
public class StorageService {

    static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/webp", "image/gif");
    static final Set<String> VIDEO_TYPES = Set.of("video/mp4", "video/quicktime", "video/webm");
    static final Set<String> AUDIO_TYPES = Set.of("audio/mpeg", "audio/wav", "audio/mp4");
    static final String DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
    static final String XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";
    static final String PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation";
    /** Documents : PDF et formats bureautiques courants (livrables de conseil : audit, plan, calendrier éditorial). */
    static final Set<String> DOCUMENT_TYPES = Set.of("application/pdf", DOCX, XLSX, PPTX, "text/plain", "text/csv");

    private final S3Client s3;
    private final S3Presigner presigner;
    private final StorageProperties props;

    public StorageService(S3Client s3, S3Presigner presigner, StorageProperties props) {
        this.s3 = s3;
        this.presigner = presigner;
        this.props = props;
    }

    /** Déduit le type de média d'un type MIME autorisé ; 415 sinon. */
    public MediaType mediaTypeOf(String contentType) {
        String ct = normalize(contentType);
        if (IMAGE_TYPES.contains(ct)) {
            return MediaType.IMAGE;
        }
        if (VIDEO_TYPES.contains(ct)) {
            return MediaType.VIDEO;
        }
        if (AUDIO_TYPES.contains(ct)) {
            return MediaType.AUDIO;
        }
        if (DOCUMENT_TYPES.contains(ct)) {
            return MediaType.DOCUMENT;
        }
        throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "UNSUPPORTED_MEDIA_TYPE",
                "Content type not allowed: " + contentType);
    }

    /** Contrôle type MIME et taille ; 415 / 413 / 400 sinon. */
    public MediaType validate(String contentType, long sizeBytes) {
        MediaType type = mediaTypeOf(contentType);
        if (sizeBytes <= 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "VALIDATION_FAILED", "sizeBytes must be positive");
        }
        long max = type == MediaType.IMAGE || type == MediaType.DOCUMENT ? props.maxImageBytes() : props.maxVideoBytes();
        if (sizeBytes > max) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "FILE_TOO_LARGE",
                    "File exceeds the maximum size of " + max + " bytes for " + type);
        }
        return type;
    }

    /** URL pré-signée PUT : le type MIME et la taille exacte font partie de la signature. */
    public PresignedUpload presignUpload(String key, String contentType, long sizeBytes) {
        String ct = normalize(contentType);
        Duration ttl = Duration.ofMinutes(props.presignTtlMinutes());
        PutObjectRequest put = PutObjectRequest.builder()
                .bucket(props.bucket())
                .key(key)
                .contentType(ct)
                .contentLength(sizeBytes)
                .build();
        PresignedPutObjectRequest signed = presigner.presignPutObject(PutObjectPresignRequest.builder()
                .signatureDuration(ttl)
                .putObjectRequest(put)
                .build());
        Map<String, String> headers = new LinkedHashMap<>();
        signed.signedHeaders().forEach((name, values) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.equals("host") && !lower.equals("content-length")) {
                headers.put(name, String.join(",", values));
            }
        });
        return new PresignedUpload(signed.url().toString(), "PUT", headers, key, Instant.now().plus(ttl));
    }

    /** Métadonnées de l'objet s'il existe. */
    public Optional<StoredObject> head(String key) {
        try {
            HeadObjectResponse response = s3.headObject(HeadObjectRequest.builder()
                    .bucket(props.bucket()).key(key).build());
            return Optional.of(new StoredObject(key, response.contentLength(), response.contentType()));
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        } catch (S3Exception e) {
            if (e.statusCode() == 404) {
                return Optional.empty();
            }
            throw e;
        }
    }

    /** Supprime un objet (sans erreur s'il n'existe plus). */
    public void delete(String key) {
        s3.deleteObject(DeleteObjectRequest.builder().bucket(props.bucket()).key(key).build());
    }

    /** Flux de lecture de l'objet (analyse antivirus) ; à fermer par l'appelant. */
    public InputStream open(String key) {
        return s3.getObject(GetObjectRequest.builder().bucket(props.bucket()).key(key).build());
    }

    /** URL de téléchargement pré-signée, valable quelques minutes : un fichier n'est jamais servi par une URL permanente. */
    public String presignDownload(String key) {
        return presigner.presignGetObject(GetObjectPresignRequest.builder()
                .signatureDuration(Duration.ofMinutes(props.presignTtlMinutes()))
                .getObjectRequest(GetObjectRequest.builder().bucket(props.bucket()).key(key).build())
                .build()).url().toString();
    }

    public String publicUrl(String key) {
        String base = props.endpoint().endsWith("/")
                ? props.endpoint().substring(0, props.endpoint().length() - 1)
                : props.endpoint();
        return base + "/" + props.bucket() + "/" + key;
    }

    public static String extensionOf(String contentType) {
        return switch (normalize(contentType)) {
            case "image/jpeg" -> "jpg";
            case "image/png" -> "png";
            case "image/webp" -> "webp";
            case "image/gif" -> "gif";
            case "video/mp4" -> "mp4";
            case "video/quicktime" -> "mov";
            case "video/webm" -> "webm";
            case "audio/mpeg" -> "mp3";
            case "audio/wav" -> "wav";
            case "audio/mp4" -> "m4a";
            case "application/pdf" -> "pdf";
            case DOCX -> "docx";
            case XLSX -> "xlsx";
            case PPTX -> "pptx";
            case "text/plain" -> "txt";
            case "text/csv" -> "csv";
            default -> "bin";
        };
    }

    private static String normalize(String contentType) {
        return contentType == null ? "" : contentType.trim().toLowerCase(Locale.ROOT);
    }

    public record PresignedUpload(String uploadUrl, String method, Map<String, String> headers,
                                  String storageKey, Instant expiresAt) {
    }

    public record StoredObject(String key, Long sizeBytes, String contentType) {
    }
}
