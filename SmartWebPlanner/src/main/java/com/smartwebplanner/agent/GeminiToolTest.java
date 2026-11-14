/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

import com.google.gson.JsonObject;
/**
 *
 * @author danielmarmolejo
 */
public class GeminiToolTest {
    public static void main(String[] args){
        try{
            GeminiClient gemini = new GeminiClient();
            
            JsonObject functionCall = gemini.generateToolCall(
            "Show me my upcoming assignments.");
            
            String toolName = functionCall.get("name").getAsString();
            
            System.out.println("Gemini requested tool: " + toolName);
            System.out.println("Arguments: " + functionCall.getAsJsonObject("args"));
            System.out.println("Supported tool: " + ToolExecutor.isSupportedTool(toolName));
        } catch (Exception e){
            e.printStackTrace();
        }
    }
}
