package org.example.vertexaiexample.controller;

import org.example.vertexaiexample.common.ApiResponse;
import org.example.vertexaiexample.dto.request.ChatRequest;
import org.example.vertexaiexample.dto.response.AiResponse;
import org.example.vertexaiexample.dto.response.ChatResponse;
import org.example.vertexaiexample.service.AiService;
import org.example.vertexaiexample.service.ChatService;
import org.example.vertexaiexample.service.FileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/api/test")
public class TestController {

    @Autowired
    private ChatService chatService;

    @Autowired
    private AiService aiService;

    @Autowired
    private FileService fileService;

    @GetMapping("/chat")
    public ApiResponse<ChatResponse> chat() throws IOException, InterruptedException {
        ChatRequest chatRequest = new ChatRequest("test");
        return ApiResponse.success(chatService.chat(chatRequest));
    }

    @PostMapping("/chat/airesponse")
    public ApiResponse<AiResponse> chatAiResponse(@ModelAttribute ChatRequest request){
        return ApiResponse.success(aiService.call(request).getEntity());
    }



}
