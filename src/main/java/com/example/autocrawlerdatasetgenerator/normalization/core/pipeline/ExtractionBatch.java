package com.example.autocrawlerdatasetgenerator.normalization.core.pipeline;

import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Entity;
import com.example.autocrawlerdatasetgenerator.normalization.core.entities.Relation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class ExtractionBatch {
    private final List<Entity> entities = new ArrayList<>();
    private final List<Relation> relations = new ArrayList<>();
    private final List<String> notes = new ArrayList<>();

    public static ExtractionBatch empty() {
        return new ExtractionBatch();
    }

    public ExtractionBatch addEntity(Entity entity) {
        if (entity != null) {
            entities.add(entity);
        }
        return this;
    }

    public ExtractionBatch addRelation(Relation relation) {
        if (relation != null) {
            relations.add(relation);
        }
        return this;
    }

    public ExtractionBatch addNote(String note) {
        if (note != null && !note.isBlank()) {
            notes.add(note.trim());
        }
        return this;
    }

    public List<Entity> entities() {
        return Collections.unmodifiableList(entities);
    }

    public List<Relation> relations() {
        return Collections.unmodifiableList(relations);
    }

    public List<String> notes() {
        return Collections.unmodifiableList(notes);
    }
}
