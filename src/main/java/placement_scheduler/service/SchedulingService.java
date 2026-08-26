package placement_scheduler.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import placement_scheduler.entity.Company;
import placement_scheduler.entity.CompanySlot;
import placement_scheduler.entity.Interview;
import placement_scheduler.entity.Panel;
import placement_scheduler.entity.Room;
import placement_scheduler.entity.Shortlist;
import placement_scheduler.entity.UnscheduledReason;
import placement_scheduler.repository.UnscheduledReasonRepository;
import placement_scheduler.repository.CompanyRepository;
import placement_scheduler.repository.CompanySlotRepository;
import placement_scheduler.repository.InterviewRepository;
import placement_scheduler.repository.PanelRepository;
import placement_scheduler.repository.RoomRepository;
import placement_scheduler.repository.ShortlistRepository;

import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class SchedulingService {

        private final InterviewRepository interviewRepository;
        private final CompanySlotRepository companySlotRepository;
        private final PanelRepository panelRepository;
        private final RoomRepository roomRepository;
        private final CompanyRepository companyRepository;
        private final ShortlistRepository shortlistRepository;
        private final UnscheduledReasonRepository unscheduledReasonRepository;

        public SchedulingService(
                        InterviewRepository interviewRepository,
                        CompanySlotRepository companySlotRepository,
                        PanelRepository panelRepository,
                        RoomRepository roomRepository,
                        CompanyRepository companyRepository,
                        ShortlistRepository shortlistRepository,
                        UnscheduledReasonRepository unscheduledReasonRepository) {

                this.interviewRepository = interviewRepository;
                this.companySlotRepository = companySlotRepository;
                this.panelRepository = panelRepository;
                this.roomRepository = roomRepository;
                this.companyRepository = companyRepository;
                this.shortlistRepository = shortlistRepository;
                this.unscheduledReasonRepository = unscheduledReasonRepository;
        }

        /**
         * Runs a full, fresh scheduling pass.
         *
         * IMPORTANT: every call resets ALL interviews (regardless of current
         * status) back to UNSCHEDULED with null panel/room/day/start/end, then
         * schedules everything from scratch. This is deliberate — calling this
         * API twice must not layer a second pass on top of a partially
         * scheduled state, or leave stale SCHEDULED rows around from a
         * previous run whose underlying data (dataset, capacity, etc.) may
         * have since changed. A separate, minimal-disturbance REPLAN method
         * belongs on top of this later for handling live disruptions — this
         * method is intentionally "start over," not "resume" or "patch."
         */
        @Transactional
        public void generateSchedule() {

                System.out.println("========================================");
                System.out.println("Starting interview scheduling...");
                System.out.println("========================================");

                resetAllInterviews();

                List<Interview> interviews = interviewRepository.findByStatus("UNSCHEDULED");

                System.out.println("Interviews to schedule: " + interviews.size());

                List<Company> companies = companyRepository.findAll();

                Map<Long, Company> companyMap = companies.stream()
                                .collect(Collectors.toMap(Company::getCompanyId, company -> company));

                System.out.println("Companies loaded: " + companies.size());

                // ------------------------------------------------------------
                // Priority ordering: process higher-priority companies first,
                // and within a company, higher-ranked (more preferred) students
                // first. Without this, room/panel/time conflicts are resolved by
                // arbitrary DB row order instead of the priority structure the
                // dataset was actually designed around.
                // ------------------------------------------------------------

                Map<String, Integer> shortlistRankByCompanyAndStudent = buildShortlistRankIndex();

                interviews.sort(
                                Comparator
                                                .comparing((Interview i) -> companyMap
                                                                .get(i.getCompany().getCompanyId()).getPriorityTier())
                                                .thenComparing(i -> shortlistRankByCompanyAndStudent.getOrDefault(
                                                                rankKey(i.getCompany().getCompanyId(),
                                                                                i.getStudent().getStudentId()),
                                                                Integer.MAX_VALUE)));

                // ------------------------------------------------------------
                // Prefetch everything once instead of re-querying per interview
                // (previously findByCompanyCompanyId and findAll() ran inside the
                // per-interview loop — an N+1 query pattern).
                // ------------------------------------------------------------

                Map<Long, List<CompanySlot>> companySlotsByCompany = companySlotRepository.findAll()
                                .stream()
                                .collect(Collectors.groupingBy(cs -> cs.getCompany().getCompanyId()));

                Map<Long, List<Panel>> panelsByCompany = panelRepository.findAll()
                                .stream()
                                .collect(Collectors.groupingBy(p -> p.getCompany().getCompanyId()));

                List<Room> allRooms = roomRepository.findAll();

                // Indexed conflict tracker — avoids re-scanning every previously
                // scheduled interview on every candidate slot check.
                ScheduleIndex scheduleIndex = new ScheduleIndex();

                int scheduledCount = 0;
                int unscheduledCount = 0;

                for (Interview interview : interviews) {

                        Company company = companyMap.get(interview.getCompany().getCompanyId());

                        if (company == null) {

                                interview.setStatus("UNSCHEDULED");

                                interview.setUpdatedAt(
                                                LocalDateTime.now());

                                saveUnscheduledReason(
                                                interview,
                                                "COMPANY_NOT_FOUND");

                                unscheduledCount++;

                                continue;
                        }

                        List<CompanySlot> companySlots = companySlotsByCompany.getOrDefault(company.getCompanyId(),
                                        List.of());

                        List<Panel> panels = panelsByCompany.getOrDefault(company.getCompanyId(), List.of());

                        boolean scheduled = tryScheduleInterview(
                                        interview,
                                        company,
                                        companySlots,
                                        panels,
                                        allRooms,
                                        scheduleIndex);

                        if (scheduled) {
                                scheduleIndex.record(interview);
                                scheduledCount++;
                        } else {
                                unscheduledCount++;
                        }
                }

                interviewRepository.saveAll(interviews);

                System.out.println("Scheduled interviews: " + scheduledCount);
                System.out.println("Unscheduled interviews: " + unscheduledCount);
                System.out.println("========================================");
                System.out.println("Scheduling completed.");
                System.out.println("========================================");
        }

        /**
         * Resets every interview row to a clean UNSCHEDULED state, regardless
         * of its current status. Called at the start of every
         * generateSchedule() run so the API is idempotent: calling it twice
         * in a row always produces a fresh full schedule, never a stale mix
         * of old and new assignments.
         */
        private void resetAllInterviews() {

                List<Interview> allInterviews = interviewRepository.findAll();

                for (Interview interview : allInterviews) {
                        interview.setPanel(null);
                        interview.setRoom(null);
                        interview.setDay(null);
                        interview.setStartTime(null);
                        interview.setEndTime(null);
                        interview.setStatus("UNSCHEDULED");
                        interview.setUpdatedAt(LocalDateTime.now());
                }

                interviewRepository.saveAll(allInterviews);

                System.out.println(allInterviews.size() + " interviews reset to UNSCHEDULED before scheduling.");
        }

        /**
         * Builds a lookup of shortlist rank keyed by "companyId_studentId", so
         * the main scheduling loop can order students within a company by how
         * strongly that company preferred them, without re-querying per
         * interview.
         */
        private Map<String, Integer> buildShortlistRankIndex() {

                List<Shortlist> shortlists = shortlistRepository.findAll();

                Map<String, Integer> rankIndex = new HashMap<>();

                for (Shortlist shortlist : shortlists) {
                        rankIndex.put(
                                        rankKey(
                                                        shortlist.getCompany().getCompanyId(),
                                                        shortlist.getStudent().getStudentId()),
                                        shortlist.getRank());
                }

                return rankIndex;
        }

        private String rankKey(Long companyId, Long studentId) {
                return companyId + "_" + studentId;
        }

        private void markUnscheduled(
                        Interview interview,
                        Company company,
                        ScheduleIndex scheduleIndex) {

                interview.setStatus("UNSCHEDULED");

                interview.setUpdatedAt(
                                LocalDateTime.now());

                String reason = determineUnscheduledReason(
                                interview,
                                company,
                                scheduleIndex);

                saveUnscheduledReason(
                                interview,
                                reason);
        }

        private String determineUnscheduledReason(
                        Interview interview,
                        Company company,
                        ScheduleIndex scheduleIndex) {

                Long studentId = interview.getStudent().getStudentId();

                int duration = company.getInterviewDurationMin();

                List<CompanySlot> companySlots = companySlotRepository.findByCompanyCompanyId(
                                company.getCompanyId());

                if (companySlots.isEmpty()) {
                        return "NO_COMPANY_SLOT";
                }

                List<Panel> panels = panelRepository.findByCompanyCompanyId(
                                company.getCompanyId());

                List<Room> rooms = roomRepository.findAll();

                boolean studentConflict = false;
                boolean panelAvailable = false;
                boolean roomAvailable = false;

                for (CompanySlot companySlot : companySlots) {

                        List<TimeSlot> possibleSlots = generateTimeSlots(
                                        companySlot.getDay(),
                                        companySlot.getStartTime(),
                                        companySlot.getEndTime(),
                                        duration);

                        for (TimeSlot timeSlot : possibleSlots) {

                                /*
                                 * Check student.
                                 */
                                if (!scheduleIndex.isStudentFree(
                                                studentId,
                                                timeSlot.getDay(),
                                                timeSlot.getStartTime(),
                                                timeSlot.getEndTime())) {

                                        studentConflict = true;
                                        continue;
                                }

                                /*
                                 * Check whether at least one panel
                                 * is available.
                                 */
                                boolean panelAvailableForSlot = false;

                                for (Panel panel : panels) {

                                        if (scheduleIndex.isPanelFree(
                                                        panel.getPanelId(),
                                                        timeSlot.getDay(),
                                                        timeSlot.getStartTime(),
                                                        timeSlot.getEndTime())) {

                                                panelAvailableForSlot = true;
                                                panelAvailable = true;
                                                break;
                                        }
                                }

                                if (!panelAvailableForSlot) {
                                        continue;
                                }

                                /*
                                 * Check whether at least one room
                                 * is available.
                                 */
                                boolean roomAvailableForSlot = false;

                                for (Room room : rooms) {

                                        if (scheduleIndex.isRoomFree(
                                                        room.getRoomId(),
                                                        timeSlot.getDay(),
                                                        timeSlot.getStartTime(),
                                                        timeSlot.getEndTime())) {

                                                roomAvailableForSlot = true;
                                                roomAvailable = true;
                                                break;
                                        }
                                }

                                if (!roomAvailableForSlot) {
                                        continue;
                                }
                        }
                }

                /*
                 * No panel is available anywhere.
                 */
                if (!panelAvailable) {
                        return "PANEL_UNAVAILABLE";
                }

                /*
                 * No room is available anywhere.
                 */
                if (!roomAvailable) {
                        return "ROOM_UNAVAILABLE";
                }

                /*
                 * Student had conflicts across the
                 * available candidate times.
                 */
                if (studentConflict) {
                        return "STUDENT_CONFLICT";
                }

                return "NO_FEASIBLE_COMBINATION";
        }

        private boolean tryScheduleInterview(
                        Interview interview,
                        Company company,
                        List<CompanySlot> companySlots,
                        List<Panel> panels,
                        List<Room> rooms,
                        ScheduleIndex scheduleIndex) {

                Long studentId = interview.getStudent().getStudentId();
                int duration = company.getInterviewDurationMin();

                for (CompanySlot companySlot : companySlots) {

                        List<TimeSlot> possibleSlots = generateTimeSlots(
                                        companySlot.getDay(),
                                        companySlot.getStartTime(),
                                        companySlot.getEndTime(),
                                        duration);

                        for (TimeSlot timeSlot : possibleSlots) {

                                if (!scheduleIndex.isStudentFree(
                                                studentId, timeSlot.getDay(), timeSlot.getStartTime(),
                                                timeSlot.getEndTime())) {
                                        continue;
                                }

                                for (Panel panel : panels) {

                                        if (!scheduleIndex.isPanelFree(
                                                        panel.getPanelId(), timeSlot.getDay(), timeSlot.getStartTime(),
                                                        timeSlot.getEndTime())) {
                                                continue;
                                        }

                                        for (Room room : rooms) {

                                                if (!scheduleIndex.isRoomFree(
                                                                room.getRoomId(), timeSlot.getDay(),
                                                                timeSlot.getStartTime(), timeSlot.getEndTime())) {
                                                        continue;
                                                }

                                                interview.setDay(timeSlot.getDay());
                                                interview.setStartTime(timeSlot.getStartTime());
                                                interview.setEndTime(timeSlot.getEndTime());
                                                interview.setPanel(panel);
                                                interview.setRoom(room);
                                                interview.setStatus("SCHEDULED");
                                                interview.setUpdatedAt(LocalDateTime.now());

                                                return true;
                                        }
                                }
                        }
                }

                markUnscheduled(
                                interview,
                                company,
                                scheduleIndex);

                return false;
        }

        private void saveUnscheduledReason(
                        Interview interview,
                        String reason) {

                UnscheduledReason unscheduledReason = new UnscheduledReason();

                unscheduledReason.setInterview(interview);

                unscheduledReason.setReason(reason);

                unscheduledReason.setLoggedAt(
                                LocalDateTime.now());

                unscheduledReasonRepository.save(
                                unscheduledReason);
        }

        /**
         * Generates consecutive, non-overlapping candidate slots of fixed
         * duration across a company's availability window.
         */
        private List<TimeSlot> generateTimeSlots(
                        int day,
                        LocalTime startTime,
                        LocalTime endTime,
                        int interviewDurationMinutes) {

                List<TimeSlot> slots = new ArrayList<>();

                LocalTime current = startTime;

                while (!current.plusMinutes(interviewDurationMinutes).isAfter(endTime)) {

                        LocalTime slotEnd = current.plusMinutes(interviewDurationMinutes);

                        slots.add(new TimeSlot(day, current, slotEnd));

                        current = slotEnd;
                }

                return slots;
        }

        /**
         * Tracks student/panel/room occupancy as scheduling proceeds, indexed
         * by resource id so each availability check only scans that specific
         * resource's own already-scheduled interviews — not the entire
         * growing list of everything scheduled so far. Replaces the previous
         * O(total scheduled) linear scan per check with an O(interviews for
         * this one resource) scan, which stays small even as the overall
         * schedule grows large.
         */
        private static class ScheduleIndex {

                private final Map<Long, List<Interview>> byStudent = new HashMap<>();
                private final Map<Long, List<Interview>> byPanel = new HashMap<>();
                private final Map<Long, List<Interview>> byRoom = new HashMap<>();

                boolean isStudentFree(Long studentId, int day, LocalTime start, LocalTime end) {
                        return isFree(byStudent.get(studentId), day, start, end);
                }

                boolean isPanelFree(Long panelId, int day, LocalTime start, LocalTime end) {
                        return isFree(byPanel.get(panelId), day, start, end);
                }

                boolean isRoomFree(Long roomId, int day, LocalTime start, LocalTime end) {
                        return isFree(byRoom.get(roomId), day, start, end);
                }

                private boolean isFree(List<Interview> existing, int day, LocalTime start, LocalTime end) {

                        if (existing == null) {
                                return true;
                        }

                        for (Interview interview : existing) {

                                if (interview.getDay() == null || interview.getDay() != day) {
                                        continue;
                                }

                                if (interview.getStartTime() == null || interview.getEndTime() == null) {
                                        continue;
                                }

                                if (overlaps(interview.getStartTime(), interview.getEndTime(), start, end)) {
                                        return false;
                                }
                        }

                        return true;
                }

                private boolean overlaps(
                                LocalTime existingStart,
                                LocalTime existingEnd,
                                LocalTime candidateStart,
                                LocalTime candidateEnd) {

                        return existingStart.isBefore(candidateEnd) && existingEnd.isAfter(candidateStart);
                }

                void record(Interview interview) {

                        byStudent
                                        .computeIfAbsent(interview.getStudent().getStudentId(), k -> new ArrayList<>())
                                        .add(interview);

                        byPanel
                                        .computeIfAbsent(interview.getPanel().getPanelId(), k -> new ArrayList<>())
                                        .add(interview);

                        byRoom
                                        .computeIfAbsent(interview.getRoom().getRoomId(), k -> new ArrayList<>())
                                        .add(interview);
                }
        }
}
