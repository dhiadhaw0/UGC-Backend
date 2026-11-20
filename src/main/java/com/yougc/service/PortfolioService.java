package com.yougc.service;

import com.yougc.dto.Commands.PortfolioItemCreate;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.Views.PortfolioItemView;
import com.yougc.entity.CreatorPortfolioItem;
import com.yougc.enums.MediaType;
import com.yougc.exception.ApiException;
import com.yougc.exception.ConflictException;
import com.yougc.exception.ResourceNotFoundException;
import com.yougc.mapper.ProfileMapper;
import com.yougc.repository.PortfolioItemRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Portfolio : upload direct par URL pré-signée (étape 1 : presign, étape 2 : enregistrement après upload).
 * La clé de stockage est toujours préfixée par l'id du créateur : on ne peut enregistrer que ses propres fichiers.
 */
@Service
public class PortfolioService {

    private final PortfolioItemRepository items;
    private final CreatorProfileService profiles;
    private final StorageService storage;
    private final PlatformSettingsService settings;
    private final ProfileMapper mapper;
    private final FileService fileService;
    private final Clock clock;

    public PortfolioService(PortfolioItemRepository items, CreatorProfileService profiles, StorageService storage,
                            PlatformSettingsService settings, ProfileMapper mapper, FileService fileService, Clock clock) {
        this.items = items;
        this.profiles = profiles;
        this.storage = storage;
        this.settings = settings;
        this.mapper = mapper;
        this.fileService = fileService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public StorageService.PresignedUpload presign(UUID userId, PresignRequest request) {
        UUID creatorId = profiles.creatorIdOf(userId);
        storage.validate(request.contentType(), request.sizeBytes());
        assertBelowLimit(creatorId);
        String key = keyPrefix(creatorId) + UUID.randomUUID() + "." + StorageService.extensionOf(request.contentType());
        return storage.presignUpload(key, request.contentType(), request.sizeBytes());
    }

    @Transactional
    public PortfolioItemView add(UUID userId, PortfolioItemCreate cmd) {
        UUID creatorId = profiles.creatorIdOf(userId);
        if (!cmd.storageKey().startsWith(keyPrefix(creatorId)) || cmd.storageKey().contains("..")) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FOREIGN_STORAGE_KEY", "This file does not belong to you");
        }
        if (items.existsByCreatorIdAndStorageKey(creatorId, cmd.storageKey())) {
            throw new ConflictException("PORTFOLIO_ITEM_EXISTS", "This file is already in your portfolio");
        }
        assertBelowLimit(creatorId);
        StorageService.StoredObject object = storage.head(cmd.storageKey())
                .orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST, "UPLOAD_NOT_FOUND",
                        "No uploaded file found for this key; upload it with the pre-signed URL first"));
        MediaType type = storage.validate(object.contentType(), object.sizeBytes() == null ? 0 : object.sizeBytes());

        fileService.register(userId, cmd.storageKey(), object.contentType(),
                object.sizeBytes() == null ? 0 : object.sizeBytes(), com.yougc.enums.FilePurpose.PORTFOLIO);
        int position = cmd.position() != null ? cmd.position() : items.maxPosition(creatorId) + 1;
        CreatorPortfolioItem item = items.save(new CreatorPortfolioItem(creatorId, storage.publicUrl(cmd.storageKey()),
                cmd.storageKey(), type, cmd.title(), cmd.description(), position));
        return mapper.toView(item);
    }

    /** Suppression logique (l'objet reste en stockage, rien n'est effacé physiquement). */
    @Transactional
    public void delete(UUID userId, UUID itemId) {
        UUID creatorId = profiles.creatorIdOf(userId);
        CreatorPortfolioItem item = items.findByIdAndCreatorId(itemId, creatorId)
                .orElseThrow(() -> new ResourceNotFoundException("portfolio item", itemId));
        item.markDeleted(clock.instant());
    }

    /** Propriétaire (utilisateur) d'un élément de portfolio ; 404 s'il n'existe pas. */
    @Transactional(readOnly = true)
    public UUID userIdOfItem(UUID itemId) {
        CreatorPortfolioItem item = items.findById(itemId).orElseThrow(() -> new ResourceNotFoundException("portfolio item", itemId));
        return profiles.userIdOfCreator(item.getCreatorId());
    }

    /** Titres d'éléments de portfolio, pour la file de modération (une requête). */
    @Transactional(readOnly = true)
    public java.util.Map<UUID, String> titles(java.util.Collection<UUID> itemIds) {
        java.util.Map<UUID, String> out = new java.util.HashMap<>();
        if (!itemIds.isEmpty()) {
            items.findAllById(itemIds).forEach(i -> out.put(i.getId(), i.getTitle() == null ? "[sans titre]" : i.getTitle()));
        }
        return out;
    }

    /** Retire un élément du profil (modération). @return l'utilisateur propriétaire, à prévenir */
    @Transactional
    public UUID removeByModeration(UUID itemId) {
        CreatorPortfolioItem item = items.findById(itemId).orElseThrow(() -> new ResourceNotFoundException("portfolio item", itemId));
        item.markDeleted(clock.instant());
        return profiles.userIdOfCreator(item.getCreatorId());
    }

    /** Un élément de portfolio dont le fichier est infecté disparaît du profil (suppression logique). */
    @Transactional
    public void removeInfected(String storageKey) {
        items.findByStorageKey(storageKey).ifPresent(item -> item.markDeleted(clock.instant()));
    }

    private void assertBelowLimit(UUID creatorId) {
        int max = settings.getInt(PlatformSettingsService.Keys.PORTFOLIO_MAX_ITEMS);
        if (items.countByCreatorId(creatorId) >= max) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "PORTFOLIO_FULL",
                    "A portfolio can hold at most " + max + " items");
        }
    }

    private static String keyPrefix(UUID creatorId) {
        return "creators/" + creatorId + "/portfolio/";
    }
}
