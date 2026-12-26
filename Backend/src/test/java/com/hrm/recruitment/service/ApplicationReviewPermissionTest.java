package com.hrm.recruitment.service;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.exception.AppException;
import com.hrm.recruitment.entity.Application;
import com.hrm.recruitment.entity.ApplicationStatus;
import com.hrm.recruitment.entity.JobPosting;
import com.hrm.recruitment.entity.RecruitmentAction;
import com.hrm.recruitment.repository.ApplicationRepository;
import com.hrm.security.CustomUserDetails;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ApplicationReviewPermissionTest {

    private static final long HR = 1L;
    private static final long TECH = 11L;
    private static final long SALES = 12L;

    @Mock private ApplicationRepository applications;
    @Mock private DepartmentRepository departments;
    @Mock private RecruitmentTransitionService transitions;
    @InjectMocks private ApplicationService service;

    private final Application application = new Application();

    @BeforeEach
    void setUp() {
        JobPosting posting = new JobPosting();
        posting.setTargetRole(Role.NHAN_VIEN);
        posting.setDepartmentId(TECH);
        application.setJobPosting(posting);
        when(applications.findById(5L)).thenReturn(Optional.of(application));
        department(HR, "Nhân sự");
        department(TECH, "Công nghệ");
        department(SALES, "Kinh doanh");
    }

    @Test
    void otherDepartmentsCannotHandleTheHrCvStep() {
        application.setApprovalStatus(ApplicationStatus.PENDING_HR_CV_REVIEW);

        for (Role role : new Role[]{Role.TRUONG_PHONG, Role.GIAM_DOC_PHONG_BAN}) {
            assertForbidden(() -> approve(user(role, TECH)));
            assertForbidden(() -> service.rejectApplication(5L, user(role, TECH), "lý do", null, "k"));
        }
        verifyNoInteractions(transitions);
    }

    @Test
    void hrApprovesFirstThenTheHiringDepartment() {
        application.setApprovalStatus(ApplicationStatus.PENDING_HR_CV_REVIEW);
        approve(user(Role.TRUONG_PHONG, HR));
        verify(transitions).transitionApplication(eq(application), eq(RecruitmentAction.APPROVE_HR_CV),
                any(), any(), any(), any(), any());

        application.setApprovalStatus(ApplicationStatus.PENDING_TECH_CV_REVIEW);
        approve(user(Role.TRUONG_PHONG, TECH));
        verify(transitions).transitionApplication(eq(application), eq(RecruitmentAction.APPROVE_TECH_CV),
                any(), any(), any(), any(), any());
    }

    @Test
    void wrongDepartmentGetsTheRealReasonInsteadOfAServerError() {
        application.setApprovalStatus(ApplicationStatus.PENDING_TECH_CV_REVIEW);

        AppException error = assertForbidden(() -> approve(user(Role.TRUONG_PHONG, SALES)));

        assertEquals("Bạn không có quyền duyệt hồ sơ chuyên môn của phòng ban khác", error.getMessage());
    }

    private void approve(CustomUserDetails user) {
        service.approveApplication(5L, user, "nhận xét", null, "k");
    }

    private AppException assertForbidden(org.junit.jupiter.api.function.Executable action) {
        AppException error = assertThrows(AppException.class, action);
        assertEquals(HttpStatus.FORBIDDEN, error.getStatus());
        return error;
    }

    private void department(long id, String name) {
        Department department = new Department();
        department.setTenPhong(name);
        when(departments.findById(id)).thenReturn(Optional.of(department));
    }

    private CustomUserDetails user(Role role, long departmentId) {
        CustomUserDetails user = mock(CustomUserDetails.class);
        when(user.getRole()).thenReturn(role);
        when(user.getDepartmentId()).thenReturn(departmentId);
        when(user.getUserId()).thenReturn(9L);
        when(user.getHoTen()).thenReturn("Người duyệt");
        return user;
    }
}
