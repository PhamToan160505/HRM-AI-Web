package com.hrm.attendance.dto;

import com.hrm.attendance.entity.Attendance;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AttendanceDaySummaryTest {

    private static final LocalDate FRIDAY = LocalDate.of(2026, 12, 25);

    @Test
    void absentIsEveryoneWithoutPunchOrApprovedLeave() {
        var day = AttendanceDaySummary.of(FRIDAY, false, 10, List.of(
                row(1, "PRESENT", null), row(2, "LATE", null), row(3, "ABSENT", "APPROVED")));

        assertEquals(1, day.present());
        assertEquals(1, day.late());
        assertEquals(1, day.onLeave());
        assertEquals(7, day.absent());
    }

    @Test
    void weekendAndHolidayDoNotCountAbsence() {
        assertEquals(0, AttendanceDaySummary.of(FRIDAY.plusDays(1), false, 10, List.of()).absent());
        assertEquals(0, AttendanceDaySummary.of(FRIDAY, true, 10, List.of()).absent());
        assertEquals(10, AttendanceDaySummary.of(FRIDAY, true, 10, List.of()).notCheckedIn());
    }

    private Attendance row(long employeeId, String status, String exceptionStatus) {
        return Attendance.builder().employeeId(employeeId).date(FRIDAY)
                .status(status).exceptionStatus(exceptionStatus).build();
    }
}
