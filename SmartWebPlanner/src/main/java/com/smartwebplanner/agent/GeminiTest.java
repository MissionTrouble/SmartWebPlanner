/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

/**
 *
 * @author danielmarmolejo
 */
public class GeminiTest {
    
    public static void main(String[] args){
        try{
            GeminiClient gemini = new GeminiClient();
            
            String response = gemini.generateResponse(
                    "You are an AI student planner. "
            + "Explain how you would help a student "
            + "organize three assignments due this week.");
            
            System.out.println("Gemini response: ");
            System.out.println(response);
        } catch (Exception e){
            System.err.println("Gemini test failed: " + e.getMessage());
        }
    }
   
}
