package com.yougc.controller;

import com.yougc.dto.ChatDtos.ConversationView;
import com.yougc.dto.ChatDtos.MessageView;
import com.yougc.dto.ChatDtos.SendMessageRequest;
import com.yougc.dto.Commands.PresignRequest;
import com.yougc.dto.PageResponse;
import com.yougc.security.CurrentUser;
import com.yougc.service.ChatService;
import com.yougc.service.StorageService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/** Messagerie REST (l'envoi en temps réel passe par le WebSocket STOMP /ws). */
@RestController
@RequestMapping("/api/v1/conversations")
@Tag(name = "chat")
public class ChatController {

    private final ChatService chat;

    public ChatController(ChatService chat) {
        this.chat = chat;
    }

    @GetMapping
    @Operation(summary = "Mes conversations, avec dernier message et nombre de messages non lus")
    public List<ConversationView> conversations() {
        return chat.myConversations(CurrentUser.id());
    }

    @GetMapping("/{id}/messages")
    @Operation(summary = "Historique paginé des messages (du plus récent au plus ancien)")
    public PageResponse<MessageView> messages(@PathVariable UUID id, @ParameterObject Pageable pageable) {
        return chat.messages(CurrentUser.id(), id, pageable);
    }

    @PostMapping("/{id}/messages")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Envoie un message TEXT ou FILE (diffusé en temps réel aux abonnés du WebSocket)")
    public MessageView send(@PathVariable UUID id, @Valid @RequestBody SendMessageRequest request) {
        return chat.send(CurrentUser.id(), id, request.messageType(), request.content(), request.storageKey());
    }

    @PostMapping("/{id}/uploads/presign")
    @Operation(summary = "URL pré-signée pour téléverser une pièce jointe (puis envoyer un message FILE avec la storageKey)")
    public StorageService.PresignedUpload presign(@PathVariable UUID id, @Valid @RequestBody PresignRequest request) {
        return chat.presign(CurrentUser.id(), id, request);
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Accusé de lecture : marque la conversation comme lue")
    public void read(@PathVariable UUID id) {
        chat.markRead(CurrentUser.id(), id);
    }
}
