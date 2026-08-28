package placement_scheduler.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import placement_scheduler.controller.PanelDropRequest;
import placement_scheduler.controller.RoomUnavailableRequest;
import placement_scheduler.entity.DisruptionEvent;
import placement_scheduler.entity.Interview;
import placement_scheduler.entity.Panel;
import placement_scheduler.entity.ReplanRun;
import placement_scheduler.entity.Room;
import placement_scheduler.entity.UnscheduledReason;
import placement_scheduler.repository.DisruptionEventRepository;
import placement_scheduler.repository.InterviewRepository;
import placement_scheduler.repository.PanelRepository;
import placement_scheduler.repository.RoomRepository;
import placement_scheduler.repository.UnscheduledReasonRepository;
import placement_scheduler.repository.ReplanRunRepository;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class DisruptionService {

        private final DisruptionEventRepository disruptionEventRepository;
        private final PanelRepository panelRepository;
        private final RoomRepository roomRepository;
        private final InterviewRepository interviewRepository;
        private final UnscheduledReasonRepository unscheduledReasonRepository;
        private final SchedulingService schedulingService;
        private final ReplanRunRepository replanRunRepository;

        public DisruptionService(
                        DisruptionEventRepository disruptionEventRepository,
                        PanelRepository panelRepository,
                        RoomRepository roomRepository,
                        InterviewRepository interviewRepository,
                        UnscheduledReasonRepository unscheduledReasonRepository,
                        ReplanRunRepository replanRunRepository,
                        SchedulingService schedulingService) {

                this.disruptionEventRepository = disruptionEventRepository;
                this.panelRepository = panelRepository;
                this.roomRepository = roomRepository;
                this.interviewRepository = interviewRepository;
                this.unscheduledReasonRepository = unscheduledReasonRepository;
                this.replanRunRepository = replanRunRepository;
                this.schedulingService = schedulingService;
        }

        @Transactional
        public ReplanResult handlePanelDrop(
                        PanelDropRequest request) {

                // ============================================================
                // 1. Validate panel
                // ============================================================

                Panel panel = panelRepository
                                .findById(request.getPanelId())
                                .orElseThrow(() -> new IllegalArgumentException(
                                                "No panel found with id "
                                                                + request.getPanelId()));

                if ("INACTIVE".equals(panel.getStatus())) {

                        throw new IllegalStateException(
                                        "Panel "
                                                        + request.getPanelId()
                                                        + " is already INACTIVE.");
                }

                // ============================================================
                // 2. Parse effective time
                // ============================================================

                LocalTime effectiveTime;

                try {

                        effectiveTime = LocalTime.parse(
                                        request.getEffectiveTime());

                } catch (Exception e) {

                        throw new IllegalArgumentException(
                                        "Invalid effectiveTime. Use HH:mm format, e.g. 13:00.");
                }

                // ============================================================
                // 3. Validate day
                // ============================================================

                if (request.getDay() == null
                                || request.getDay() <= 0) {

                        throw new IllegalArgumentException(
                                        "Day must be greater than 0.");
                }

                // ============================================================
                // 4. Deactivate panel
                //
                // This prevents the replanning engine from selecting this
                // panel again.
                // ============================================================

                panel.setStatus("INACTIVE");

                panelRepository.save(panel);

                // ============================================================
                // 5. Create disruption event
                // ============================================================

                DisruptionEvent event = new DisruptionEvent();

                event.setEventType(
                                "PANEL_DROP");

                event.setTargetType(
                                "PANEL");

                event.setTargetId(
                                panel.getPanelId());

                event.setDetails(
                                request.getDetails());

                event.setOccurredAt(
                                LocalDateTime.now());

                event = disruptionEventRepository.save(event);

                // ============================================================
                // 6. Find affected interviews
                //
                // Two cases:
                //
                // A) Interview is already running when panel drops
                //
                // Example:
                // 12:45 - 13:15
                // Panel drops at 13:00
                //
                // B) Interview starts at or after the drop
                //
                // Example:
                // 13:00 - 13:15
                // 13:15 - 13:30
                // ============================================================

                List<Interview> affectedInterviews = new ArrayList<>();

                // A. Interview crossing the disruption time
                affectedInterviews.addAll(
                                interviewRepository
                                                .findInterviewsOverlappingPanelDrop(
                                                                panel.getPanelId(),
                                                                request.getDay(),
                                                                "SCHEDULED",
                                                                effectiveTime));

                // B. Interviews starting at or after disruption time
                affectedInterviews.addAll(
                                interviewRepository
                                                .findInterviewsStartingAfterPanelDrop(
                                                                panel.getPanelId(),
                                                                request.getDay(),
                                                                "SCHEDULED",
                                                                effectiveTime));

                ReplanRun replanRun = new ReplanRun();

                replanRun.setEvent(event);
                replanRun.setStartedAt(LocalDateTime.now());
                replanRun.setStatus("RUNNING");
                replanRun.setInterviewsAffected(affectedInterviews.size());
                replanRun.setInterviewsMoved(0);
                replanRun.setInterviewsCancelled(0);
                replanRun = replanRunRepository.save(replanRun);

                // ============================================================
                // 7. Remove duplicate interviews
                //
                // We use interviewId as the unique key.
                // ============================================================

                Map<Long, Interview> uniqueInterviews = new LinkedHashMap<>();

                for (Interview interview : affectedInterviews) {

                        uniqueInterviews.put(
                                        interview.getInterviewId(),
                                        interview);
                }

                affectedInterviews = new ArrayList<>(
                                uniqueInterviews.values());

                List<UnscheduledReason> disruptionReasons = new ArrayList<>();

                for (Interview interview : affectedInterviews) {
                        UnscheduledReason reason = new UnscheduledReason();
                        reason.setInterview(interview);
                        reason.setReason("PANEL_DROP_DISRUPTION (event #" + event.getEventId() + ")");
                        reason.setLoggedAt(LocalDateTime.now());
                        disruptionReasons.add(reason);
                }

                unscheduledReasonRepository.saveAll(disruptionReasons);

                // ============================================================
                // 8. Display disruption information
                // ============================================================

                System.out.println(
                                "========================================");

                System.out.println(
                                "PANEL DROP DISRUPTION");

                System.out.println(
                                "Panel ID: "
                                                + panel.getPanelId());

                System.out.println(
                                "Day: "
                                                + request.getDay());

                System.out.println(
                                "Effective time: "
                                                + effectiveTime);

                System.out.println(
                                "Disruption event ID: "
                                                + event.getEventId());

                System.out.println(
                                "Affected interviews: "
                                                + affectedInterviews.size());

                System.out.println(
                                "========================================");

                // ============================================================
                // 9. Release old assignments
                //
                // We do NOT permanently delete the interviews.
                // They remain in the database and will be replanned.
                // ============================================================

                for (Interview interview : affectedInterviews) {

                        System.out.println(
                                        "Releasing interview "
                                                        + interview.getInterviewId()
                                                        + " | Old day: "
                                                        + interview.getDay()
                                                        + " | Old time: "
                                                        + interview.getStartTime()
                                                        + " - "
                                                        + interview.getEndTime()
                                                        + " | Old panel: "
                                                        + (interview.getPanel() != null
                                                                        ? interview.getPanel()
                                                                                        .getPanelId()
                                                                        : null)
                                                        + " | Old room: "
                                                        + (interview.getRoom() != null
                                                                        ? interview.getRoom()
                                                                                        .getRoomId()
                                                                        : null));

                        interview.setPanel(null);
                        interview.setRoom(null);
                        interview.setDay(null);
                        interview.setStartTime(null);
                        interview.setEndTime(null);

                        interview.setStatus(
                                        "UNSCHEDULED");

                        interview.setUpdatedAt(
                                        LocalDateTime.now());
                }

                interviewRepository.saveAll(
                                affectedInterviews);

                // ============================================================
                // 10. Replan the entire batch
                //
                // SchedulingService will:
                //
                // - consider only ACTIVE panels and AVAILABLE rooms
                // - check company slots
                // - check student conflicts
                // - check panel conflicts
                // - check room conflicts
                // - schedule what is possible
                // - leave impossible interviews UNSCHEDULED
                // - record failure reasons
                // - log an InterviewChange row for every successful replan,
                // tagged with THIS event's type (PANEL_DROP), not a
                // hardcoded label — matters now that replanInterviews() is
                // shared with handleRoomUnavailable() below.
                // ============================================================

                System.out.println(
                                "Starting batch replanning...");

                ReplanResult result = schedulingService.replanInterviews(
                                affectedInterviews,
                                replanRun.getReplanId(),
                                event.getEventType(),
                                request.getDay(),
                                effectiveTime);

                replanRun.setCompletedAt(LocalDateTime.now());
                replanRun.setStatus("COMPLETED");
                replanRun.setInterviewsMoved(result.getReplannedCount());
                replanRun.setInterviewsCancelled(result.getFailedCount());

                replanRunRepository.save(replanRun);

                // ============================================================
                // 11. Final result
                // ============================================================

                System.out.println(
                                "========================================");

                System.out.println(
                                "PANEL DROP PROCESSING COMPLETED");

                System.out.println(
                                "Panel ID: "
                                                + panel.getPanelId());

                System.out.println(
                                "Affected interviews: "
                                                + affectedInterviews.size());

                System.out.println(
                                "Successfully replanned: "
                                                + result.getReplannedCount());

                System.out.println(
                                "Failed to replan: "
                                                + result.getFailedCount());

                System.out.println(
                                "========================================");

                return result;
        }

        @Transactional
        public ReplanResult handleRoomUnavailable(
                        RoomUnavailableRequest request) {

                // ============================================================
                // 1. Validate room
                // ============================================================

                Room room = roomRepository
                                .findById(request.getRoomId())
                                .orElseThrow(() -> new IllegalArgumentException(
                                                "No room found with id "
                                                                + request.getRoomId()));

                // Rooms use "AVAILABLE" / "UNAVAILABLE" (matching the
                // generator's convention), not "ACTIVE" / "INACTIVE" like
                // panels — the literal status string matters here since
                // SchedulingService filters rooms by exactly "AVAILABLE".
                if ("UNAVAILABLE".equals(room.getStatus())) {

                        throw new IllegalStateException(
                                        "Room "
                                                        + request.getRoomId()
                                                        + " is already UNAVAILABLE.");
                }

                // ============================================================
                // 2. Parse effective time
                // ============================================================

                LocalTime effectiveTime;

                try {

                        effectiveTime = LocalTime.parse(
                                        request.getEffectiveTime());

                } catch (Exception e) {

                        throw new IllegalArgumentException(
                                        "Invalid effectiveTime. Use HH:mm format, e.g. 13:00.");
                }

                // ============================================================
                // 3. Validate day
                // ============================================================

                if (request.getDay() == null
                                || request.getDay() <= 0) {

                        throw new IllegalArgumentException(
                                        "Day must be greater than 0.");
                }

                // ============================================================
                // 4. Deactivate room
                //
                // This prevents the replanning engine from selecting this
                // room again, on any day.
                // ============================================================

                room.setStatus("UNAVAILABLE");

                roomRepository.save(room);

                // ============================================================
                // 5. Create disruption event
                // ============================================================

                DisruptionEvent event = new DisruptionEvent();

                event.setEventType(
                                "ROOM_UNAVAILABLE");

                event.setTargetType(
                                "ROOM");

                event.setTargetId(
                                room.getRoomId());

                event.setDetails(
                                request.getDetails());

                event.setOccurredAt(
                                LocalDateTime.now());

                event = disruptionEventRepository.save(event);

                // ============================================================
                // 6. Find affected interviews
                //
                // Same two cases as panel drop, keyed on room instead. UNLIKE
                // a panel drop, this can span MULTIPLE different companies at
                // once, since a room isn't owned by any one company.
                //
                // A) Interview is already running when the room goes down
                // B) Interview starts at or after the disruption
                // ============================================================

                List<Interview> affectedInterviews = new ArrayList<>();

                // A. Interview crossing the disruption time
                affectedInterviews.addAll(
                                interviewRepository
                                                .findInterviewsOverlappingRoomDrop(
                                                                room.getRoomId(),
                                                                request.getDay(),
                                                                "SCHEDULED",
                                                                effectiveTime));

                // B. Interviews starting at or after disruption time
                affectedInterviews.addAll(
                                interviewRepository
                                                .findInterviewsStartingAfterRoomDrop(
                                                                room.getRoomId(),
                                                                request.getDay(),
                                                                "SCHEDULED",
                                                                effectiveTime));

                ReplanRun replanRun = new ReplanRun();
                replanRun.setEvent(event);
                replanRun.setStartedAt(LocalDateTime.now());
                replanRun.setStatus("RUNNING");
                replanRun.setInterviewsAffected(affectedInterviews.size());
                replanRun.setInterviewsMoved(0);
                replanRun.setInterviewsCancelled(0);

                replanRun = replanRunRepository.save(replanRun);

                // ============================================================
                // 7. Remove duplicate interviews
                // ============================================================

                Map<Long, Interview> uniqueInterviews = new LinkedHashMap<>();

                for (Interview interview : affectedInterviews) {

                        uniqueInterviews.put(
                                        interview.getInterviewId(),
                                        interview);
                }

                affectedInterviews = new ArrayList<>(
                                uniqueInterviews.values());

                List<UnscheduledReason> disruptionReasons = new ArrayList<>();

                for (Interview interview : affectedInterviews) {
                        UnscheduledReason reason = new UnscheduledReason();
                        reason.setInterview(interview);
                        reason.setReason("ROOM_UNAVAILABLE_DISRUPTION (event #" + event.getEventId() + ")");
                        reason.setLoggedAt(LocalDateTime.now());
                        disruptionReasons.add(reason);
                }

                unscheduledReasonRepository.saveAll(disruptionReasons);

                // ============================================================
                // 8. Display disruption information
                // ============================================================

                System.out.println(
                                "========================================");

                System.out.println(
                                "ROOM UNAVAILABILITY DISRUPTION");

                System.out.println(
                                "Room ID: "
                                                + room.getRoomId());

                System.out.println(
                                "Day: "
                                                + request.getDay());

                System.out.println(
                                "Effective time: "
                                                + effectiveTime);

                System.out.println(
                                "Disruption event ID: "
                                                + event.getEventId());

                System.out.println(
                                "Affected interviews: "
                                                + affectedInterviews.size()
                                                + " (may span multiple companies)");

                System.out.println(
                                "========================================");

                // ============================================================
                // 9. Release old assignments
                // ============================================================

                for (Interview interview : affectedInterviews) {

                        System.out.println(
                                        "Releasing interview "
                                                        + interview.getInterviewId()
                                                        + " | Company: "
                                                        + interview.getCompany().getCompanyId()
                                                        + " | Old day: "
                                                        + interview.getDay()
                                                        + " | Old time: "
                                                        + interview.getStartTime()
                                                        + " - "
                                                        + interview.getEndTime()
                                                        + " | Old panel: "
                                                        + (interview.getPanel() != null
                                                                        ? interview.getPanel()
                                                                                        .getPanelId()
                                                                        : null)
                                                        + " | Old room: "
                                                        + (interview.getRoom() != null
                                                                        ? interview.getRoom()
                                                                                        .getRoomId()
                                                                        : null));

                        interview.setPanel(null);
                        interview.setRoom(null);
                        interview.setDay(null);
                        interview.setStartTime(null);
                        interview.setEndTime(null);

                        interview.setStatus(
                                        "UNSCHEDULED");

                        interview.setUpdatedAt(
                                        LocalDateTime.now());
                }

                interviewRepository.saveAll(
                                affectedInterviews);

                // ============================================================
                // 10. Replan the entire batch
                // ============================================================

                System.out.println(
                                "Starting batch replanning...");

                ReplanResult result = schedulingService.replanInterviews(
                                affectedInterviews,
                                replanRun.getReplanId(),
                                event.getEventType(),
                                request.getDay(),
                                effectiveTime);

                replanRun.setCompletedAt(LocalDateTime.now());
                replanRun.setStatus("COMPLETED");
                replanRun.setInterviewsMoved(result.getReplannedCount());
                replanRun.setInterviewsCancelled(result.getFailedCount());

                replanRunRepository.save(replanRun);
                // ============================================================
                // 11. Final result
                // ============================================================

                System.out.println(
                                "========================================");

                System.out.println(
                                "ROOM UNAVAILABILITY PROCESSING COMPLETED");

                System.out.println(
                                "Room ID: "
                                                + room.getRoomId());

                System.out.println(
                                "Affected interviews: "
                                                + affectedInterviews.size());

                System.out.println(
                                "Successfully replanned: "
                                                + result.getReplannedCount());

                System.out.println(
                                "Failed to replan: "
                                                + result.getFailedCount());

                System.out.println(
                                "========================================");

                return result;
        }
}