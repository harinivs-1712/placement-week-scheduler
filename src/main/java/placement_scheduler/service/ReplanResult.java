package placement_scheduler.service;
 
/**
 * Result of a batch replan operation — how many of the affected interviews
 * were successfully re-placed vs. still couldn't be scheduled.
 */
public class ReplanResult {
 
    private final int replannedCount;
    private final int failedCount;
 
    public ReplanResult(int replannedCount, int failedCount) {
        this.replannedCount = replannedCount;
        this.failedCount = failedCount;
    }
 
    public int getReplannedCount() {
        return replannedCount;
    }
 
    public int getFailedCount() {
        return failedCount;
    }
}