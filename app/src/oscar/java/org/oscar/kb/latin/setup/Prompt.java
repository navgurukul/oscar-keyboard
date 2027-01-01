package org.oscar.kb.latin.setup;

import androidx.room.Entity;
import androidx.room.PrimaryKey;

/** One dictated text. Changing the fields needs a new version and a migration in {@link AppDatabase}. */
@Entity(tableName = "prompts")
public class Prompt {
    @PrimaryKey(autoGenerate = true)
    private int id;
    private final String userInput;
    private final long timestamp;

    public Prompt(String userInput, long timestamp) {
        this.userInput = userInput;
        this.timestamp = timestamp;
    }

    public int getId() {
        return id;
    }

    public void setId(int id) {
        this.id = id;
    }

    public String getUserInput() {
        return userInput;
    }

    public long getTimestamp() {
        return timestamp;
    }
}
