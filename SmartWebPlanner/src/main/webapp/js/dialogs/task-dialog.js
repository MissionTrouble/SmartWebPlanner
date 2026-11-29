
import { api } from "../util/api.js";

export function createTaskDialog() {
    const dialog = document.getElementById("task-dialog");
    const form = document.getElementById("task-form");
    const title = document.getElementById("task-title");
    const deadline = document.getElementById("task-deadline");
    const estimate = document.getElementById("task-estimate");
    const priority = document.getElementById("task-priority");
    const frequency = document.getElementById("task-frequency"); 
    const repeatUntil = document.getElementById("task-repeat-until");
    const notes = document.getElementById("task-notes"); 
    
    const recurrenceFields = document.getElementById("task-recurrence-fields");
    
    const preview = document.getElementById("task-recurrence-preview");
    
    const error = document.getElementById("task-error");
    const success = document.getElementById("task-success");
    const saveBtn = document.getElementById("task-save-btn");
    const cancelBtn = document.getElementById("task-cancel-btn"); 
    
    let saving = false; 
    
    function open(){
        form.reset();
        error.hidden = true;
        success.hidden = true;
        updateRecurrenceFields(); 
        
        dialog.showModal();
        title.focus();
    }
    
    function updateRecurrenceFields(){
        const recurring = frequency.value !== ""; 
        
        recurrenceFields.hidden = !recurring; 
        deadline.required = recurring;
        repeatUntil.disabled = !recurring;
        repeatUntil.required = recurring; 
        
        repeatUntil.min = deadline.value ? deadline.value.slice(0, 10) : "";
        
        if (!recurring){
            repeatUntil.value = "";
            preview.textContent = ""; 
            return;
        }
        
        updatePreview();
    }
    
    function updatePreview(){
        if (!deadline.value || !repeatUntil.value){
            preview.textContent = "Select a first deadline and an end date."; 
            return;
        }
        
        const count = countOccurrences(
                deadline.value.slice(0, 10),
                frequency.value, 
                repeatUntil.value); 
                
        if (count === 0){
            preview.textContent = "The end date cannot precede the first deadline.";
        } else if (count > 366){
            preview.textContent = "A recurring series cannot exceed 366 tasks."; 
        } else {
            preview.textContent = `${count} task${count === 1 ? "" : "s"} will be created.`;
        }
    }
    
    frequency.addEventListener("change", updateRecurrenceFields); 
    deadline.addEventListener("input", updateRecurrenceFields); 
    repeatUntil.addEventListener("input", updateRecurrenceFields);
    cancelBtn.addEventListener("click", () => {
        if (!saving) dialog.close();
    }); 
    dialog.addEventListener("cancel", e => {
        if (saving) e.preventDefault();
    });
    form.addEventListener("submit", async e => {
        e.preventDefault();
        
        if (saving) return;
        
        error.hidden = true;
        success.hidden = true;
        
        const body = {
            title: title.value.trim(),
            priority: priority.value,
            notes: notes.value.trim()
        }; 
        
        if (!body.title){
            showError("Please enter a task title.");
            return;
        }
        
        if (deadline.value){
            body.deadline = deadline.value;
        }
        
        if (estimate.value){
            body.estimate_minutes = Number(estimate.value);
        }
        
        if (frequency.value){
            if (!deadline.value || !repeatUntil.value){
                showError("Recurring tasks require a deadline and an end date.");
                return;
            }
            
            const count = countOccurrences(
                    deadline.value.slice(0, 10),
                    frequency.value,
                    repeatUntil.value);
            
            if (count === 0){
                showError("The end date cannot precede the first deadline.");
                return;
            }
            
            if (count > 366){
                showError("A recurring series cannot exceed 366 tasks.");
                return;
            }
            
            body.frequency = frequency.value;
            body.repeat_until = repeatUntil.value;
        }
        
        saving = true;
        saveBtn.disabled = true;
        cancelBtn.disabled = true;
        saveBtn.textContent = "Saving... ";
        
        try{
            console.log("Task request:", JSON.stringify(body)); 
            const result = await api("tasks", {method: "POST", body});
            
            console.log("Task response:", result);
            
            if (result.recurrence_id != null){
                success.textContent = `Successfully created ${result.count} recurring tasks.`;
            } else {
                success.textContent = "Task created successfully.";
            }
            
            form.reset();
            updateRecurrenceFields();
            success.hidden = false;
        } catch (err) {
            showError(err.message || "Unable to create task.");
        } finally {
            saving = false;
            saveBtn.disabled = false;
            cancelBtn.disabled = false;
            saveBtn.textContent = "Save";
        }
    });
    
    function showError(message){
        error.textContent = message;
        error.hidden = false;
    }
    
    return { open }; 
}


/*
 * Calculates a preview of the number of occurrences.
 * UTC is used for date calculations to avoid daylight
 * saving time affecting calculations.
 */
function countOccurrences(firstDate, frequency, endDate){
    const first = new Date(firstDate + "T00:00:00Z");
    const end = new Date(endDate + "T00:00:00Z");
    
    if (end < first){
        return 0;
    }
    
    let count = 0; 
    for (let i = 0; i < 367; i++){
        const current = new Date(first);
        
        switch (frequency){
            case "daily":
                current.setUTCDate(first.getUTCDate() + i);
                break;
            case "weekly":
                current.setUTCDate(first.getUTCDate() + 7 * i); 
                break;
            case "biweekly":
                current.setUTCDate(first.getUTCDate() + 14 * i);
                break;
            case "monthly":
                current.setUTCDate(1); 
                current.setUTCMonth(first.getUTCMonth() + i);
                
                const lastDay = new Date(Date.UTC(
                        current.getUTCFullYear(), 
                        current.getUTCMonth() + 1,
                        0)).getUTCDate();
                        
                current.setUTCDate(Math.min(first.getUTCDate(), lastDay));
                break;
            default:
                return 0;
        }   
        
        if (current > end) break;
        count++;
    }
    
    return count; 
}