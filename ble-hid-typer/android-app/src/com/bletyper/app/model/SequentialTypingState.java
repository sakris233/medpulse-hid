package com.bletyper.app.model;

import com.bletyper.app.model.HisSectionEngine.HisSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure-Java state machine for sequential HIS section typing. Countdowns are driven by explicit
 * one-second ticks so a Handler, Timer, or preview can own scheduling.
 */
public final class SequentialTypingState {
    public enum Phase {
        IDLE,
        COUNTDOWN,
        TYPING,
        PAUSED,
        COMPLETED,
        STOPPED
    }

    public static final int DEFAULT_SWITCH_DELAY_SECONDS = 3;

    private List<HisSection> sections = Collections.emptyList();
    private Phase phase = Phase.IDLE;
    private int currentIndex = -1;
    private int remainingSeconds;
    private int switchDelaySeconds = DEFAULT_SWITCH_DELAY_SECONDS;
    private final Set<Integer> completedIndexes = new LinkedHashSet<>();
    private final Set<Integer> skippedIndexes = new LinkedHashSet<>();

    public SequentialTypingState() {
        this(DEFAULT_SWITCH_DELAY_SECONDS);
    }

    public SequentialTypingState(int switchDelaySeconds) {
        validateDelay(switchDelaySeconds);
        this.switchDelaySeconds = switchDelaySeconds;
    }

    /**
     * Immutable view of one state-machine position. Index sets and the section list are defensive
     * unmodifiable copies. {@link #currentSection} is null in IDLE and terminal phases.
     */
    public static final class Snapshot {
        public final Phase phase;
        public final int currentIndex;
        public final int remainingSeconds;
        public final int switchDelaySeconds;
        public final HisSection currentSection;
        public final List<HisSection> sections;
        public final Set<Integer> completedIndexes;
        public final Set<Integer> skippedIndexes;

        private Snapshot(
                Phase phase,
                int currentIndex,
                int remainingSeconds,
                int switchDelaySeconds,
                HisSection currentSection,
                List<HisSection> sections,
                Set<Integer> completedIndexes,
                Set<Integer> skippedIndexes) {
            this.phase = phase;
            this.currentIndex = currentIndex;
            this.remainingSeconds = remainingSeconds;
            this.switchDelaySeconds = switchDelaySeconds;
            this.currentSection = currentSection;
            this.sections = sections;
            this.completedIndexes = completedIndexes;
            this.skippedIndexes = skippedIndexes;
        }

        public Phase getPhase() {
            return phase;
        }

        public int getCurrentIndex() {
            return currentIndex;
        }

        public int getRemainingSeconds() {
            return remainingSeconds;
        }

        public int getSwitchDelaySeconds() {
            return switchDelaySeconds;
        }

        public HisSection getCurrentSection() {
            return currentSection;
        }

        public List<HisSection> getSections() {
            return sections;
        }

        public Set<Integer> getCompletedIndexes() {
            return completedIndexes;
        }

        public Set<Integer> getSkippedIndexes() {
            return skippedIndexes;
        }

        public int getSectionCount() {
            return sections.size();
        }

        public int getCompletedCount() {
            return completedIndexes.size();
        }

        public int getSkippedCount() {
            return skippedIndexes.size();
        }

        public boolean hasCurrentSection() {
            return currentSection != null;
        }

        public boolean canTypeCurrent() {
            return phase == Phase.TYPING && currentSection != null;
        }

        public boolean canResume() {
            return phase == Phase.PAUSED && currentSection != null;
        }

        public boolean isFinished() {
            return phase == Phase.COMPLETED;
        }

        public boolean isTerminal() {
            return phase == Phase.COMPLETED || phase == Phase.STOPPED;
        }
    }

    public List<HisSection> getSections() {
        return sections;
    }

    public int getSwitchDelaySeconds() {
        return switchDelaySeconds;
    }

    public Phase getPhase() {
        return phase;
    }

    public int getCurrentIndex() {
        return currentIndex;
    }

    public int getRemainingSeconds() {
        return remainingSeconds;
    }

    public HisSection getCurrentSection() {
        return isCurrentAvailable() ? sections.get(currentIndex) : null;
    }

    public Snapshot getSnapshot() {
        return snapshot();
    }

    public Snapshot snapshot() {
        HisSection current = isCurrentAvailable() ? sections.get(currentIndex) : null;
        Set<Integer> completed = Collections.unmodifiableSet(new LinkedHashSet<>(completedIndexes));
        Set<Integer> skipped = Collections.unmodifiableSet(new LinkedHashSet<>(skippedIndexes));
        return new Snapshot(
                phase,
                currentIndex,
                remainingSeconds,
                switchDelaySeconds,
                current,
                sections,
                completed,
                skipped);
    }

    /** Starts at section 0 using a newly configured delay and clears prior progress. */
    public Snapshot start(List<HisSection> sections, int switchDelaySeconds) {
        validateDelay(switchDelaySeconds);
        List<HisSection> safeSections = copySections(sections);

        this.switchDelaySeconds = switchDelaySeconds;
        this.sections = safeSections;
        this.completedIndexes.clear();
        this.skippedIndexes.clear();
        if (safeSections.isEmpty()) {
            this.phase = Phase.IDLE;
            this.currentIndex = -1;
            this.remainingSeconds = 0;
        } else {
            this.phase = Phase.COUNTDOWN;
            this.currentIndex = 0;
            this.remainingSeconds = switchDelaySeconds;
        }
        return snapshot();
    }

    /** Starts at section 0 using this instance's configured delay (3 seconds by default). */
    public Snapshot start(List<HisSection> sections) {
        return start(sections, switchDelaySeconds);
    }

    /** Decrements an active countdown. Safe no-op in every non-countdown phase. */
    public Snapshot tickOneSecond() {
        if (phase != Phase.COUNTDOWN || !hasStoredCurrent()) {
            return snapshot();
        }
        if (remainingSeconds > 1) {
            remainingSeconds--;
        } else {
            remainingSeconds = 0;
            phase = Phase.TYPING;
        }
        return snapshot();
    }

    /** Completes the current typing section and advances, or enters COMPLETED after the last one. */
    public Snapshot onCurrentSectionTyped() {
        if (phase != Phase.TYPING || !hasStoredCurrent()) {
            return snapshot();
        }
        completedIndexes.add(currentIndex);
        skippedIndexes.remove(currentIndex);
        advanceOrComplete(currentIndex);
        return snapshot();
    }

    /** Pauses COUNTDOWN or TYPING while retaining the current position and remaining value. */
    public Snapshot pause() {
        if ((phase == Phase.COUNTDOWN || phase == Phase.TYPING) && hasStoredCurrent()) {
            phase = Phase.PAUSED;
        }
        return snapshot();
    }

    /** Resumes a paused section with a fresh full countdown. */
    public Snapshot resume() {
        if (phase == Phase.PAUSED && hasStoredCurrent()) {
            phase = Phase.COUNTDOWN;
            remainingSeconds = switchDelaySeconds;
        }
        return snapshot();
    }

    /** Records the current section as skipped and advances to the next non-skipped section. */
    public Snapshot skipCurrent() {
        if (!isCurrentAvailable() || phase == Phase.COMPLETED || phase == Phase.STOPPED) {
            return snapshot();
        }
        completedIndexes.remove(currentIndex);
        skippedIndexes.add(currentIndex);
        advanceOrComplete(currentIndex);
        return snapshot();
    }

    /**
     * Reopens the current section at its index with a full countdown and clears its own status.
     * This is allowed from COUNTDOWN, TYPING, PAUSED, and COMPLETED; STOPPED requires a new start.
     */
    public Snapshot retryCurrent() {
        if (!hasStoredCurrent()) {
            return snapshot();
        }
        if (phase == Phase.STOPPED || phase == Phase.IDLE) {
            return snapshot();
        }
        completedIndexes.remove(currentIndex);
        skippedIndexes.remove(currentIndex);
        phase = Phase.COUNTDOWN;
        remainingSeconds = switchDelaySeconds;
        return snapshot();
    }

    /**
     * Selects a section and enters COUNTDOWN. Completed/skipped indexes other than the selected
     * target are preserved. A valid jump is a no-op after stop(); invalid indexes always throw.
     */
    public Snapshot jumpTo(int index) {
        if (index < 0 || index >= sections.size()) {
            throw new IllegalArgumentException(
                    "Section index out of bounds: " + index + " (size=" + sections.size() + ")");
        }
        if (phase == Phase.STOPPED) {
            return snapshot();
        }
        completedIndexes.remove(index);
        skippedIndexes.remove(index);
        currentIndex = index;
        remainingSeconds = switchDelaySeconds;
        phase = Phase.COUNTDOWN;
        return snapshot();
    }

    /** Enters STOPPED and clears the countdown. A subsequent start() begins a new run. */
    public Snapshot stop() {
        phase = Phase.STOPPED;
        remainingSeconds = 0;
        return snapshot();
    }

    private void advanceOrComplete(int processedIndex) {
        int next = nextNonSkippedAfter(processedIndex);
        if (next >= 0) {
            currentIndex = next;
            remainingSeconds = switchDelaySeconds;
            phase = Phase.COUNTDOWN;
        } else {
            remainingSeconds = 0;
            phase = Phase.COMPLETED;
        }
    }

    private int nextNonSkippedAfter(int index) {
        for (int candidate = index + 1; candidate < sections.size(); candidate++) {
            if (!skippedIndexes.contains(candidate)) {
                return candidate;
            }
        }
        return -1;
    }

    private boolean hasStoredCurrent() {
        return currentIndex >= 0 && currentIndex < sections.size();
    }

    private boolean isCurrentAvailable() {
        return hasStoredCurrent()
                && (phase == Phase.COUNTDOWN || phase == Phase.TYPING || phase == Phase.PAUSED);
    }

    private static List<HisSection> copySections(List<HisSection> input) {
        if (input == null || input.isEmpty()) {
            return Collections.emptyList();
        }
        List<HisSection> copy = new ArrayList<>(input.size());
        for (HisSection section : input) {
            if (section == null) {
                throw new IllegalArgumentException("sections must not contain null");
            }
            copy.add(section);
        }
        return Collections.unmodifiableList(copy);
    }

    private static void validateDelay(int switchDelaySeconds) {
        if (switchDelaySeconds < 1) {
            throw new IllegalArgumentException(
                    "switchDelaySeconds must be >= 1, was " + switchDelaySeconds);
        }
    }
}
