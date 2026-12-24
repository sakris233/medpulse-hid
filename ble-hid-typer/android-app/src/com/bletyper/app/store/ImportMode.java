package com.bletyper.app.store;

/** Patient backup import strategy. */
public enum ImportMode {
    /** De-duplicate by ID and retain newer existing patients, documents, and templates. */
    MERGE,
    /** Replace local patients and templates with the validated backup content. */
    REPLACE
}
