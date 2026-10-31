package com.vsoft.fitexplorer.controller;

import com.vsoft.fitexplorer.UserProfile;
import com.vsoft.fitexplorer.service.impl.TrackChatService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/activities/ask-track")
public class TrackChatController {
    private final UserProfile userProfile;
    private final TrackChatService chatService;

    public TrackChatController(UserProfile userProfile, TrackChatService chatService) {
        this.userProfile = userProfile;
        this.chatService = chatService;
    }

    public record ChatRequest(List<TrackChatService.ChatMessage> messages) {}
    public record ChatResponse(String answer) {}
    public record ChatStatus(boolean configured) {}

    @GetMapping("/status")
    public ChatStatus status() {
        return new ChatStatus(chatService.isConfigured());
    }

    @PostMapping("/chat")
    public ChatResponse ask(@RequestBody ChatRequest request) {
        return new ChatResponse(chatService.answer(userProfile.getUserId(),
                request == null ? null : request.messages()));
    }
}
