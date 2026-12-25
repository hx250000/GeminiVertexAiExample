package org.example.vertexaiexample.controller;

import com.google.protobuf.Api;
import org.example.vertexaiexample.common.ApiResponse;
import org.example.vertexaiexample.dto.request.ChatRequest;
import org.example.vertexaiexample.dto.response.AiResponse;
import org.example.vertexaiexample.dto.response.ChatResponse;
import org.example.vertexaiexample.service.AiService;
import org.example.vertexaiexample.service.ChatService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;

@RestController
@RequestMapping("/api")
public class ChatController {

    @Autowired
    private ChatService chatService;

    @Autowired
    private AiService aiService;



    @PostMapping(value = "/chat",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ChatResponse> chat(
            @ModelAttribute ChatRequest request) throws IOException, InterruptedException {

        return ApiResponse.success(chatService.chat(request));
    }



}
