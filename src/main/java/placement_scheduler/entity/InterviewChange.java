package placement_scheduler.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import java.time.LocalTime;

@Entity
@Table(name = "interview_changes")
public class InterviewChange {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long changeId;

    @ManyToOne
    @JoinColumn(name = "replan_id", nullable = false)
    private ReplanRun replanRun;

    @ManyToOne
    @JoinColumn(name = "interview_id", nullable = false)
    private Interview interview;

    private Integer oldDay;

    private Integer newDay;

    private LocalTime oldStartTime;

    private LocalTime newStartTime;

    private LocalTime oldEndTime;

    private LocalTime newEndTime;

    private Long oldRoomId;

    private Long newRoomId;

    private Long oldPanelId;

    private Long newPanelId;

    @Column(nullable = false, length = 30)
    private String changeType;

    @Column(nullable = false)
    private LocalDateTime changedAt;

    public InterviewChange() {
    }

    public Long getChangeId() {
        return changeId;
    }

    public void setChangeId(Long changeId) {
        this.changeId = changeId;
    }

    public ReplanRun getReplanRun() {
        return replanRun;
    }

    public void setReplanRun(ReplanRun replanRun) {
        this.replanRun = replanRun;
    }

    public Interview getInterview() {
        return interview;
    }

    public void setInterview(Interview interview) {
        this.interview = interview;
    }

    public Integer getOldDay() {
        return oldDay;
    }

    public void setOldDay(Integer oldDay) {
        this.oldDay = oldDay;
    }

    public Integer getNewDay() {
        return newDay;
    }

    public void setNewDay(Integer newDay) {
        this.newDay = newDay;
    }

    public LocalTime getOldStartTime() {
        return oldStartTime;
    }

    public void setOldStartTime(LocalTime oldStartTime) {
        this.oldStartTime = oldStartTime;
    }

    public LocalTime getNewStartTime() {
        return newStartTime;
    }

    public void setNewStartTime(LocalTime newStartTime) {
        this.newStartTime = newStartTime;
    }

    public LocalTime getOldEndTime() {
        return oldEndTime;
    }

    public void setOldEndTime(LocalTime oldEndTime) {
        this.oldEndTime = oldEndTime;
    }

    public LocalTime getNewEndTime() {
        return newEndTime;
    }

    public void setNewEndTime(LocalTime newEndTime) {
        this.newEndTime = newEndTime;
    }

    public Long getOldRoomId() {
        return oldRoomId;
    }

    public void setOldRoomId(Long oldRoomId) {
        this.oldRoomId = oldRoomId;
    }

    public Long getNewRoomId() {
        return newRoomId;
    }

    public void setNewRoomId(Long newRoomId) {
        this.newRoomId = newRoomId;
    }

    public Long getOldPanelId() {
        return oldPanelId;
    }

    public void setOldPanelId(Long oldPanelId) {
        this.oldPanelId = oldPanelId;
    }

    public Long getNewPanelId() {
        return newPanelId;
    }

    public void setNewPanelId(Long newPanelId) {
        this.newPanelId = newPanelId;
    }

    public String getChangeType() {
        return changeType;
    }

    public void setChangeType(String changeType) {
        this.changeType = changeType;
    }

    public LocalDateTime getChangedAt() {
        return changedAt;
    }

    public void setChangedAt(LocalDateTime changedAt) {
        this.changedAt = changedAt;
    }
}
