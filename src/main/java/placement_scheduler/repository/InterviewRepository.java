package placement_scheduler.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import placement_scheduler.entity.Interview;

import java.time.LocalTime;
import java.util.List;

@Repository
public interface InterviewRepository
        extends JpaRepository<Interview, Long> {

    List<Interview> findByStatus(String status);

    List<Interview> findByPanelPanelIdAndStatus(
            Long panelId,
            String status
    );

    @Query("""
        SELECT i
        FROM Interview i
        WHERE i.panel.panelId = :panelId
          AND i.day = :day
          AND i.status = :status
          AND i.startTime < :effectiveTime
          AND i.endTime > :effectiveTime
    """)
    List<Interview> findInterviewsOverlappingPanelDrop(
            @Param("panelId") Long panelId,
            @Param("day") Integer day,
            @Param("status") String status,
            @Param("effectiveTime") LocalTime effectiveTime
    );

    @Query("""
        SELECT i
        FROM Interview i
        WHERE i.panel.panelId = :panelId
          AND i.day = :day
          AND i.status = :status
          AND i.startTime >= :effectiveTime
    """)
    List<Interview> findInterviewsStartingAfterPanelDrop(
            @Param("panelId") Long panelId,
            @Param("day") Integer day,
            @Param("status") String status,
            @Param("effectiveTime") LocalTime effectiveTime
    );

    // ------------------------------------------------------------
    // Room-based equivalents of the two panel-drop queries above,
    // used by DisruptionService.handleRoomUnavailable(). Same overlap
    // logic — an interview already in progress when the room goes
    // down, or one starting at/after the effective time — just keyed
    // on room instead of panel. NOTE: unlike the panel queries, these
    // can return interviews belonging to several different companies
    // at once, since a room isn't owned by any one company.
    // ------------------------------------------------------------

    @Query("""
        SELECT i
        FROM Interview i
        WHERE i.room.roomId = :roomId
          AND i.day = :day
          AND i.status = :status
          AND i.startTime < :effectiveTime
          AND i.endTime > :effectiveTime
    """)
    List<Interview> findInterviewsOverlappingRoomDrop(
            @Param("roomId") Long roomId,
            @Param("day") Integer day,
            @Param("status") String status,
            @Param("effectiveTime") LocalTime effectiveTime
    );

    @Query("""
        SELECT i
        FROM Interview i
        WHERE i.room.roomId = :roomId
          AND i.day = :day
          AND i.status = :status
          AND i.startTime >= :effectiveTime
    """)
    List<Interview> findInterviewsStartingAfterRoomDrop(
            @Param("roomId") Long roomId,
            @Param("day") Integer day,
            @Param("status") String status,
            @Param("effectiveTime") LocalTime effectiveTime
    );
}