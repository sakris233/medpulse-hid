package com.bletyper.app.ble;

import com.bletyper.app.ai.DiarizedSegment;
import com.bletyper.app.ai.MedicalPromptBuilder;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Application-process singleton preserving active patient selection, unarchived audio/transcript/OCR
 * materials, and unsaved draft state across screen rotations, backgrounding, and tab navigation.
 * Pure Java with zero Android SDK dependencies.
 */
public final class WorkSessionState {

    private static final WorkSessionState INSTANCE = new WorkSessionState();

    private String activePatientId = "";
    private String activeRecordingFilePath = "";
    private final List<String> pendingAudioPaths = new ArrayList<>();
    private String activeTranscriptText = "";
    private final List<DiarizedSegment> pendingTranscriptSegments = new ArrayList<>();
    private final List<String> pendingPhotoPaths = new ArrayList<>();
    private final List<String> pendingOcrTexts = new ArrayList<>();
    private String draftText = "";
    private boolean dirty = false;
    private MedicalPromptBuilder.GenerationMode generationMode = MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD;
    private boolean includeFirstCourse = false;

    private WorkSessionState() {
    }

    public static WorkSessionState getInstance() {
        return INSTANCE;
    }

    public synchronized String getActivePatientId() {
        return activePatientId;
    }

    public synchronized void setActivePatientId(String patientId) {
        this.activePatientId = patientId != null ? patientId.trim() : "";
    }

    public synchronized String getActiveRecordingFilePath() {
        return activeRecordingFilePath;
    }

    public synchronized void setActiveRecordingFilePath(String path) {
        this.activeRecordingFilePath = path != null ? path.trim() : "";
    }

    public synchronized File getActiveRecordingFile() {
        return activeRecordingFilePath.isEmpty() ? null : new File(activeRecordingFilePath);
    }

    public synchronized void setActiveRecordingFile(File file) {
        this.activeRecordingFilePath = file != null ? file.getAbsolutePath() : "";
    }

    public synchronized void addPendingAudioPath(String path) {
        if (path == null || path.trim().isEmpty()) {
            return;
        }
        String trimmed = path.trim();
        if (!pendingAudioPaths.contains(trimmed)) {
            pendingAudioPaths.add(trimmed);
            dirty = true;
        }
    }

    public synchronized boolean removePendingAudioPath(String path) {
        if (path == null) {
            return false;
        }
        return pendingAudioPaths.remove(path.trim());
    }

    public synchronized List<String> getPendingAudioPaths() {
        return Collections.unmodifiableList(new ArrayList<>(pendingAudioPaths));
    }

    public synchronized void clearPendingAudioPaths() {
        pendingAudioPaths.clear();
    }

    public synchronized String getActiveTranscriptText() {
        return activeTranscriptText;
    }

    public synchronized void setActiveTranscriptText(String text) {
        this.activeTranscriptText = text != null ? text : "";
        if (!this.activeTranscriptText.isEmpty()) {
            this.dirty = true;
        }
    }

    public synchronized void appendTranscriptText(String chunk) {
        if (chunk == null || chunk.trim().isEmpty()) {
            return;
        }
        if (activeTranscriptText.isEmpty()) {
            activeTranscriptText = chunk.trim();
        } else {
            activeTranscriptText = activeTranscriptText + "\n" + chunk.trim();
        }
        dirty = true;
    }

    public synchronized List<DiarizedSegment> getPendingTranscriptSegments() {
        return Collections.unmodifiableList(new ArrayList<>(pendingTranscriptSegments));
    }

    public synchronized void setPendingTranscriptSegments(List<DiarizedSegment> segments) {
        pendingTranscriptSegments.clear();
        if (segments != null) {
            for (DiarizedSegment seg : segments) {
                if (seg != null && !seg.getText().isEmpty()) {
                    pendingTranscriptSegments.add(seg);
                }
            }
        }
        if (!pendingTranscriptSegments.isEmpty()) {
            dirty = true;
        }
    }

    public synchronized void addPendingTranscriptSegments(List<DiarizedSegment> segments) {
        if (segments == null) {
            return;
        }
        for (DiarizedSegment seg : segments) {
            if (seg != null && !seg.getText().isEmpty()) {
                pendingTranscriptSegments.add(seg);
                dirty = true;
            }
        }
    }

    public synchronized void clearPendingTranscriptSegments() {
        pendingTranscriptSegments.clear();
    }

    public synchronized void addPendingPhotoPath(String path) {
        if (path == null || path.trim().isEmpty()) {
            return;
        }
        String trimmed = path.trim();
        if (!pendingPhotoPaths.contains(trimmed)) {
            pendingPhotoPaths.add(trimmed);
            dirty = true;
        }
    }

    public synchronized boolean removePendingPhotoPath(String path) {
        if (path == null) {
            return false;
        }
        return pendingPhotoPaths.remove(path.trim());
    }

    public synchronized List<String> getPendingPhotoPaths() {
        return Collections.unmodifiableList(new ArrayList<>(pendingPhotoPaths));
    }

    public synchronized void clearPendingPhotoPaths() {
        pendingPhotoPaths.clear();
    }

    public synchronized void addPendingOcrText(String text) {
        if (text == null || text.trim().isEmpty()) {
            return;
        }
        pendingOcrTexts.add(text.trim());
        dirty = true;
    }

    public synchronized boolean removePendingOcrText(int index) {
        if (index < 0 || index >= pendingOcrTexts.size()) {
            return false;
        }
        pendingOcrTexts.remove(index);
        return true;
    }

    public synchronized List<String> getPendingOcrTexts() {
        return Collections.unmodifiableList(new ArrayList<>(pendingOcrTexts));
    }

    public synchronized void clearPendingOcrTexts() {
        pendingOcrTexts.clear();
    }

    public synchronized String getDraftText() {
        return draftText;
    }

    public synchronized void setDraftText(String text) {
        String next = text != null ? text : "";
        if (!next.equals(this.draftText)) {
            this.draftText = next;
            this.dirty = true;
        }
    }

    public synchronized void setDraftTextClean(String text) {
        this.draftText = text != null ? text : "";
        this.dirty = false;
    }

    public synchronized boolean isDirty() {
        return dirty;
    }

    public synchronized void setDirty(boolean dirty) {
        this.dirty = dirty;
    }

    public synchronized MedicalPromptBuilder.GenerationMode getGenerationMode() {
        return generationMode;
    }

    public synchronized void setGenerationMode(MedicalPromptBuilder.GenerationMode mode) {
        this.generationMode = mode != null ? mode : MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD;
    }

    public synchronized boolean isIncludeFirstCourse() {
        return includeFirstCourse;
    }

    public synchronized void setIncludeFirstCourse(boolean includeFirstCourse) {
        this.includeFirstCourse = includeFirstCourse;
    }

    public synchronized boolean hasPendingMaterials() {
        return !pendingAudioPaths.isEmpty()
                || !activeTranscriptText.trim().isEmpty()
                || !pendingTranscriptSegments.isEmpty()
                || !pendingPhotoPaths.isEmpty()
                || !pendingOcrTexts.isEmpty()
                || !draftText.trim().isEmpty();
    }

    /**
     * Clears unarchived materials and draft for the active patient while retaining {@link #activePatientId}.
     */
    public synchronized void clearPatientDraft() {
        activeRecordingFilePath = "";
        pendingAudioPaths.clear();
        activeTranscriptText = "";
        pendingTranscriptSegments.clear();
        pendingPhotoPaths.clear();
        pendingOcrTexts.clear();
        draftText = "";
        dirty = false;
    }

    /**
     * Resets all session state including the active patient ID and generation mode.
     */
    public synchronized void clearAll() {
        activePatientId = "";
        clearPatientDraft();
        generationMode = MedicalPromptBuilder.GenerationMode.ADMISSION_RECORD;
        includeFirstCourse = false;
    }
}
