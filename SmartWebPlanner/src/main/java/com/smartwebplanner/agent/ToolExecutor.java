/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Class.java to edit this template
 */
package com.smartwebplanner.agent;

/**
 *
 * @author danielmarmolejo
 */
public class ToolExecutor {
    
    public static boolean isSupportedTool(String toolName){
        
        if (toolName == null){
            return false;
        }
        
        
        // Define valid tools agent can request
        switch (toolName){
            case "get_tasks":
            case "create_tasks":
            case "get_availability":
                return true;
                
            default: 
                return false;
        }
    }
}
