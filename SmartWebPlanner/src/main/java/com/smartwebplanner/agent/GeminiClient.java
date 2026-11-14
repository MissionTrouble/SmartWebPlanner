/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

import com.google.gson.JsonArray; 
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest; 
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 *
 * @author danielmarmolejo
 */
public class GeminiClient {
    
    // Gemini model; can be overridden with the GEMINI_MODEL environment variable
    private static final String MODEL = envOr("GEMINI_MODEL", "gemini-3.5-flash-lite");

    // Gemini API endpoint for responses and tool calls
    // (GEMINI_BASE_URL is only for pointing tests at a local fake server)
    private static final String API_URI = envOr("GEMINI_BASE_URL", "https://generativelanguage.googleapis.com")
            + "/v1beta/models/" + MODEL + ":generateContent";
    
    private final HttpClient client; 
    
    // Initialize HTTP client 
    public GeminiClient(){
        client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    }
    
    
    // Generate a text response from Gemini using a prompt
    public String generateResponse(String prompt) throws IOException, InterruptedException {
        
        // Validate prompt and retrieve API key
        if (prompt == null || prompt.isBlank()){
            throw new IllegalArgumentException("Prompt cannot be empty."); 
        }
        
        String apiKey = System.getenv("GEMINI_API_KEY"); 
        
        if (apiKey == null || apiKey.isBlank()){
            throw new IllegalStateException("GEMINI_API_KEY is not configured."); 
        }
        
        // Construct JSON request body from user's prompt
        JsonObject textPart = new JsonObject(); 
        textPart.addProperty("text", prompt); 
        
        JsonArray parts = new JsonArray(); 
        parts.add(textPart); 
        
        JsonObject content = new JsonObject();
        content.add("parts", parts); 
        
        JsonArray contents = new JsonArray(); 
        contents.add(content); 
        
        JsonObject requestBody = new JsonObject();
        requestBody.add("contents", contents); 
        
        // Send request to Gemini
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URI))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .build(); 
        
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        
        // Check if API request was successful
        if (response.statusCode() != 200){
            throw new IOException("Gemini request failed with HTTP " + response.statusCode() + "\nDetails: " + response.body());
        }
        
        // Extract Gemini's test response
        JsonObject result = JsonParser.parseString(response.body())
                .getAsJsonObject();
        
        JsonArray candidates = result.getAsJsonArray("candidates");
        
        if (candidates == null || candidates.isEmpty()){
            throw new IOException("Gemini returned no response candidates.");
        }
        
        // Extract + combine text from response parts
        JsonArray responseParts = candidates.get(0)
                .getAsJsonObject()
                .getAsJsonObject("content")
                .getAsJsonArray("parts"); 
                
        StringBuilder answer = new StringBuilder();
        
        for (int i = 0; i < responseParts.size(); i++){
            JsonObject part = responseParts.get(i).getAsJsonObject();
            
            if (part.has("text")){
                answer.append(part.get("text").getAsString());
            }
        }
        
        // Return complete text response
        return answer.toString();
    }
    
    // Request structured function call from Gemini
    public JsonObject generateToolCall(String prompt) throws IOException, InterruptedException{
        
        if (prompt == null || prompt.isBlank()){
            throw new IllegalArgumentException("Prompt cannot be empty.");
        }
        
        String apiKey = System.getenv("GEMINI_API_KEY"); 
        
        if (apiKey == null || apiKey.isBlank()){
            throw new IllegalStateException("GEMINI_API_KEY is not configured.");
        }
        
        // Define get_tasks
        JsonObject function = new JsonObject();
        function.addProperty("name", "get_tasks");
        function.addProperty("description", 
                "Retrieve the authenticated student's tasks, " 
        + "including deadlines and priorities.");
        
        
        // Define get_tasks parameter schema
        JsonObject parameters = new JsonObject();
        
        parameters.addProperty("type", "OBJECT");
        parameters.add("properties", new JsonObject());
        parameters.add("required", new JsonArray());
        
        function.add("parameters", parameters); 
        
        // Register function declaration in available tools
        JsonArray declarations = new JsonArray();
        declarations.add(function);
        
        JsonObject tool = new JsonObject(); 
        tool.add("functionDeclarations", declarations); 
        
        JsonArray tools = new JsonArray(); 
        tools.add(tool);
        
        // Construct user message
        JsonObject textPart = new JsonObject();
        textPart.addProperty("text", prompt); 
        
        JsonArray parts = new JsonArray();
        parts.add(textPart); 
        
        JsonObject content = new JsonObject();
        content.addProperty("role", "user");
        content.add("parts", parts); 
        
        JsonArray contents = new JsonArray();
        contents.add(content); 
        
        // Build request body
        JsonObject body = new JsonObject();
        body.add("contents", contents);
        body.add("tools", tools);
        
        // Request a function call from Gemini
        JsonObject config = new JsonObject();
        JsonObject functionConfig = new JsonObject();
        functionConfig.addProperty("mode", "ANY");
        
        config.add("functionCallingConfig", functionConfig);
        body.add("toolConfig", config); 
        
        // Send function-calling request to Gemini API
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URI))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();
        
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        
        // Check if request was successful
        if (response.statusCode() != 200){
            throw new IOException("Gemini HTTP " + response.statusCode() + ": " + response.body());
        }
        
        // Parse JSON response 
        JsonObject result = JsonParser.parseString(response.body()).getAsJsonObject();
        JsonArray candidates = result.getAsJsonArray("candidates");
        
        if (candidates == null || candidates.isEmpty()){
            throw new IOException("No Gemini candidates returned."); 
        }
        
        // Search response parts for a function call
        JsonArray responseParts = candidates.get(0)
                .getAsJsonObject()
                .getAsJsonObject("content")
                .getAsJsonArray("parts");
        
        for (int i = 0; i < responseParts.size(); i++){
            JsonObject part = responseParts.get(i)
                    .getAsJsonObject(); 
            
            if (part.has("functionCall")){
                return part.getAsJsonObject("functionCall");
            }
        }
        
        // Throw exception if Gemini did not generate a function call
        throw new IOException("Gemini did not return a function call.");
    }

    /*
     * Multi-turn version used by the agent loop (PlannerAgent): sends the whole
     * conversation so far plus every tool from ToolExecutor, and returns the
     * model's reply turn ({"role":"model","parts":[...]}) unchanged, so it can
     * be appended to the conversation (Gemini 3 needs its thought signatures back).
     */
    public JsonObject generateContent(String systemPrompt, JsonArray contents, JsonArray functionDeclarations)
            throws IOException, InterruptedException {
        return generateContent(systemPrompt, contents, functionDeclarations, true);
    }

    /* Same, but allowTools=false forces a plain-text answer (functionCallingConfig mode NONE). */
    public JsonObject generateContent(String systemPrompt, JsonArray contents, JsonArray functionDeclarations,
            boolean allowTools) throws IOException, InterruptedException {

        String apiKey = System.getenv("GEMINI_API_KEY");

        if (apiKey == null || apiKey.isBlank()){
            throw new IllegalStateException("GEMINI_API_KEY is not configured.");
        }

        // System instruction: who the agent is, today's date, how to use tools
        JsonObject systemPart = new JsonObject();
        systemPart.addProperty("text", systemPrompt);
        JsonArray systemParts = new JsonArray();
        systemParts.add(systemPart);
        JsonObject systemInstruction = new JsonObject();
        systemInstruction.add("parts", systemParts);

        // Register all function declarations
        JsonObject tool = new JsonObject();
        tool.add("functionDeclarations", functionDeclarations);
        JsonArray tools = new JsonArray();
        tools.add(tool);

        JsonObject body = new JsonObject();
        body.add("systemInstruction", systemInstruction);
        body.add("contents", contents);
        body.add("tools", tools);

        if (!allowTools){
            JsonObject functionConfig = new JsonObject();
            functionConfig.addProperty("mode", "NONE");
            JsonObject config = new JsonObject();
            config.add("functionCallingConfig", functionConfig);
            body.add("toolConfig", config);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(API_URI))
                .header("Content-Type", "application/json")
                .header("x-goog-api-key", apiKey)
                .timeout(Duration.ofSeconds(60))
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()))
                .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

        JsonObject result;
        try {
            result = JsonParser.parseString(response.body()).getAsJsonObject();
        } catch (RuntimeException e) {
            result = new JsonObject();
        }

        // Report Gemini's own error message when there is one
        if (response.statusCode() != 200){
            String message = response.body();
            if (result.has("error") && result.getAsJsonObject("error").has("message")){
                message = result.getAsJsonObject("error").get("message").getAsString();
            }
            throw new IOException("Gemini API error " + response.statusCode() + ": " + message);
        }

        JsonArray candidates = result.getAsJsonArray("candidates");

        if (candidates == null || candidates.isEmpty()
                || !candidates.get(0).getAsJsonObject().has("content")){
            throw new IOException("Gemini returned no answer.");
        }

        JsonObject content = candidates.get(0).getAsJsonObject().getAsJsonObject("content");
        if (!content.has("parts")) content.add("parts", new JsonArray());
        if (!content.has("role")) content.addProperty("role", "model");
        return content;
    }

    public static String model(){
        return MODEL;
    }

    private static String envOr(String name, String fallback){
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
