package com.hrm.attendance.dto;

import com.hrm.attendance.entity.Attendance;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Tổng hợp chấm công một ngày.
 * Bảng chấm công chỉ có dòng của người đã chấm hoặc đã được duyệt nghỉ, nên số người vắng
 * phải tính bằng cách lấy tổng nhân sự trừ đi, không đếm được theo trạng thái ABSENT.
 */
public record AttendanceDaySummary(LocalDate date, boolean workingDay, long totalEmployees,
                                   long present, long late, long onLeave, long notCheckedIn) {

    public static AttendanceDaySummary of(LocalDate date, boolean holiday, long totalEmployees,
                                          Collection<Attendance> rows) {
        Set<Long> late = new HashSet<>();
        Set<Long> present = new HashSet<>();
        Set<Long> onLeave = new HashSet<>();
        for (Attendance row : rows) {
            String status = row.getStatus() == null ? "" : row.getStatus();
            if ("LATE".equals(status)) late.add(row.getEmployeeId());
            else if ("ON_LEAVE".equals(status)
                    || ("ABSENT".equals(status) && "APPROVED".equals(row.getExceptionStatus()))) {
                onLeave.add(row.getEmployeeId());
            } else if (!"ABSENT".equals(status)) present.add(row.getEmployeeId());
        }
        present.removeAll(late);
        onLeave.removeAll(late);
        onLeave.removeAll(present);
        boolean weekend = date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY;
        long notCheckedIn = Math.max(0, totalEmployees - present.size() - late.size() - onLeave.size());
        return new AttendanceDaySummary(date, !weekend && !holiday, totalEmployees,
                present.size(), late.size(), onLeave.size(), notCheckedIn);
    }

    public long presentOrLate() {
        return present + late;
    }

    /** Ngày nghỉ thì người không chấm công không bị coi là vắng. */
    public long absent() {
        return workingDay ? notCheckedIn : 0;
    }

    public String note() {
        return workingDay
                ? "absent = số người chưa chấm công và không có đơn nghỉ được duyệt"
                : "Hôm đó là cuối tuần/ngày lễ nên không tính vắng mặt";
    }
}
