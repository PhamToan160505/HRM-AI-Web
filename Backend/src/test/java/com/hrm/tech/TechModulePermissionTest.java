package com.hrm.tech;

import com.hrm.common.entity.Department;
import com.hrm.common.entity.Role;
import com.hrm.common.entity.User;
import com.hrm.common.repository.DepartmentRepository;
import com.hrm.common.repository.UserRepository;
import com.hrm.exception.AppException;
import com.hrm.notification.service.NotificationService;
import com.hrm.security.CustomUserDetails;
import com.hrm.tech.controller.TechMilestoneController;
import com.hrm.tech.controller.TechMilestoneDodController;
import com.hrm.tech.controller.TechProjectController;
import com.hrm.tech.controller.TechProjectEnvironmentController;
import com.hrm.tech.controller.TechSkillController;
import com.hrm.tech.controller.TechWorklogController;
import com.hrm.tech.security.TechAccess;
import com.hrm.tech.dto.UserSkillResponse;
import com.hrm.tech.entity.ProficiencyLevel;
import com.hrm.tech.entity.ProjectRole;
import com.hrm.tech.entity.SkillCategory;
import com.hrm.tech.entity.TechProjectMember;
import com.hrm.tech.entity.TechSkill;
import com.hrm.tech.entity.UserTechSkill;
import com.hrm.tech.repository.TechSkillRepository;
import com.hrm.tech.repository.TechProjectMemberRepository;
import com.hrm.tech.repository.UserTechCertificateRepository;
import com.hrm.tech.repository.UserTechSkillRepository;
import com.hrm.tech.service.TechSkillService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.lang.reflect.Method;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TechModulePermissionTest {

    private final TechSkillRepository skillRepository = mock(TechSkillRepository.class);
    private final UserTechSkillRepository userSkillRepository = mock(UserTechSkillRepository.class);
    private final UserTechCertificateRepository certificateRepository = mock(UserTechCertificateRepository.class);
    private final TechProjectMemberRepository memberRepository = mock(TechProjectMemberRepository.class);
    private final UserRepository userRepository = mock(UserRepository.class);
    private final DepartmentRepository departmentRepository = mock(DepartmentRepository.class);
    private final NotificationService notificationService = mock(NotificationService.class);

    private TechSkillService techSkillService;

    @BeforeEach
    void setUp() {
        techSkillService = new TechSkillService(
                skillRepository,
                userSkillRepository,
                certificateRepository,
                memberRepository,
                userRepository,
                departmentRepository,
                notificationService
        );
    }

    @Test
    void ceoAndEmployeeCannotVerifyUserSkill() {
        User ceo = User.builder().id(1L).hoTen("CEO Test").role(Role.CEO).build();
        User employee = User.builder().id(2L).hoTen("Dev Test").role(Role.NHAN_VIEN).build();

        when(userRepository.findById(1L)).thenReturn(Optional.of(ceo));
        when(userRepository.findById(2L)).thenReturn(Optional.of(employee));

        assertThrows(AppException.class, () -> techSkillService.verifyUserSkill(10L, 1L));
        assertThrows(AppException.class, () -> techSkillService.verifyUserSkill(10L, 2L));
    }

    @Test
    void techManagerCanVerifyUserSkill() {
        User manager = User.builder().id(3L).hoTen("Tech Manager").role(Role.TRUONG_PHONG).build();
        TechSkill skill = TechSkill.builder().id(5L).skillName("Java").category(SkillCategory.BACKEND).build();
        UserTechSkill userSkill = UserTechSkill.builder()
                .id(10L)
                .userId(99L)
                .skill(skill)
                .proficiencyLevel(ProficiencyLevel.SENIOR)
                .yearsOfExperience(4.0)
                .isVerified(false)
                .build();

        when(userRepository.findById(3L)).thenReturn(Optional.of(manager));
        when(userSkillRepository.findById(10L)).thenReturn(Optional.of(userSkill));
        when(userSkillRepository.save(any(UserTechSkill.class))).thenAnswer(inv -> inv.getArgument(0));

        UserSkillResponse res = techSkillService.verifyUserSkill(10L, 3L);
        assertTrue(res.getIsVerified());
        assertEquals("Tech Manager", res.getVerifierName());
    }

    @Test
    void techProjectControllerEnforcesExecutiveReadOnlyForCeo() throws NoSuchMethodException {
        assertHasCeo(TechProjectController.class, "getAllProjects", true);
        assertHasCeo(TechProjectController.class, "getBenchEngineers", true);
        assertHasCeo(TechProjectController.class, "getProjectById", true);

        assertHasCeo(TechProjectController.class, "createProject", false);
        assertHasCeo(TechProjectController.class, "updateProject", false);
        assertHasCeo(TechProjectController.class, "deleteProject", false);
        assertHasCeo(TechProjectController.class, "addMember", false);
        assertHasCeo(TechProjectController.class, "updateMember", false);
        assertHasCeo(TechProjectController.class, "removeMember", false);
    }

    @Test
    void techSkillControllerEnforcesExecutiveReadOnlyForCeo() throws NoSuchMethodException {
        assertHasCeo(TechSkillController.class, "getSkillsMatrix", true);
        assertHasCeo(TechSkillController.class, "matchSkills", true);

        assertHasCeo(TechSkillController.class, "createSkill", false);
        assertHasCeo(TechSkillController.class, "verifySkill", false);
    }

    @Test
    void techMilestoneAndWorklogControllersEnforceExecutiveReadOnlyForCeo() {
        assertHasCeo(TechMilestoneController.class, "getProjectMilestones", true);
        assertHasCeo(TechMilestoneController.class, "generateHealthBrief", true);
        assertHasCeo(TechMilestoneController.class, "createMilestone", false);
        assertHasCeo(TechMilestoneController.class, "updateMilestone", false);
        assertHasCeo(TechMilestoneController.class, "deleteMilestone", false);

        assertHasCeo(TechWorklogController.class, "getDepartmentWorklogs", true);
        assertHasCeo(TechWorklogController.class, "getDepartmentWorklogsPaginated", true);
        assertHasCeo(TechWorklogController.class, "getAnalytics", true);
        assertHasCeo(TechWorklogController.class, "approveWorklog", false);
        assertHasCeo(TechWorklogController.class, "rejectWorklog", false);
        assertHasCeo(TechWorklogController.class, "batchApproveWorklogs", false);
    }

    @Test
    void techAccessBlocksSalesAndOtherDepartmentsFromTechApis() {
        Department techDept = Department.builder().id(10L).tenPhong("Công nghệ").build();
        Department salesDept = Department.builder().id(20L).tenPhong("Kinh doanh").build();
        Department financeDept = Department.builder().id(30L).tenPhong("Tài chính - Kế toán").build();
        when(departmentRepository.findById(10L)).thenReturn(Optional.of(techDept));
        when(departmentRepository.findById(20L)).thenReturn(Optional.of(salesDept));
        when(departmentRepository.findById(30L)).thenReturn(Optional.of(financeDept));

        TechAccess techAccess = new TechAccess(departmentRepository, memberRepository);

        CustomUserDetails salesManager = new CustomUserDetails(
                User.builder().id(100L).email("sales.mgr@test").passwordHash("x").hoTen("TP KD")
                        .role(Role.TRUONG_PHONG).departmentId(20L).active(true).build());
        CustomUserDetails financeDirector = new CustomUserDetails(
                User.builder().id(101L).email("fin.dir@test").passwordHash("x").hoTen("GD TC")
                        .role(Role.GIAM_DOC_PHONG_BAN).departmentId(30L).active(true).build());
        CustomUserDetails techManager = new CustomUserDetails(
                User.builder().id(102L).email("tech.mgr@test").passwordHash("x").hoTen("TP CN")
                        .role(Role.TRUONG_PHONG).departmentId(10L).active(true).build());
        CustomUserDetails techDirector = new CustomUserDetails(
                User.builder().id(103L).email("tech.dir@test").passwordHash("x").hoTen("GD CN")
                        .role(Role.GIAM_DOC_PHONG_BAN).departmentId(10L).active(true).build());
        CustomUserDetails techDev = new CustomUserDetails(
                User.builder().id(104L).email("tech.dev@test").passwordHash("x").hoTen("Dev CN")
                        .role(Role.NHAN_VIEN).departmentId(10L).active(true).build());
        CustomUserDetails ceo = new CustomUserDetails(
                User.builder().id(105L).email("ceo@test").passwordHash("x").hoTen("CEO")
                        .role(Role.CEO).departmentId(10L).active(true).build());

        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(4L, 104L))
                .thenReturn(Optional.of(TechProjectMember.builder().userId(104L).projectRole(ProjectRole.TECH_LEAD).isActive(true).build()));
        when(memberRepository.findByProjectIdAndUserIdAndIsActiveTrue(99L, 104L))
                .thenReturn(Optional.of(TechProjectMember.builder().userId(104L).projectRole(ProjectRole.BACKEND_DEV).isActive(true).build()));

        assertFalse(techAccess.isTechMember(salesManager));
        assertFalse(techAccess.isTechManager(salesManager));
        assertFalse(techAccess.canManageProjectAgile(4L, salesManager));
        assertFalse(techAccess.isTechMember(financeDirector));
        assertFalse(techAccess.isTechManager(financeDirector));
        assertFalse(techAccess.isTechManager(ceo));

        assertTrue(techAccess.isTechMember(techManager));
        assertTrue(techAccess.isTechManager(techManager));
        assertTrue(techAccess.canManageProjectAgile(4L, techManager));
        assertFalse(techAccess.isTechDirector(techManager));

        assertTrue(techAccess.isTechMember(techDirector));
        assertTrue(techAccess.isTechManager(techDirector));
        assertTrue(techAccess.isTechDirector(techDirector));

        assertTrue(techAccess.isTechMember(techDev));
        assertFalse(techAccess.isTechManager(techDev));
        assertTrue(techAccess.isProjectTechLead(4L, techDev));
        assertTrue(techAccess.canManageProjectAgile(4L, techDev));
        assertFalse(techAccess.isProjectTechLead(99L, techDev));
        assertFalse(techAccess.canManageProjectAgile(99L, techDev));

        assertRequiresTechAccess(TechProjectController.class, "getProjectById");
        assertRequiresTechAccess(TechProjectController.class, "updateProject");
        assertRequiresTechAccess(TechProjectController.class, "deleteProject");
        assertRequiresTechAccess(TechProjectController.class, "addMember");
        assertRequiresTechAccess(TechMilestoneController.class, "createMilestone");
        assertRequiresTechAccess(TechMilestoneDodController.class, "createDodItem");
        assertRequiresTechAccess(TechProjectEnvironmentController.class, "createEnvironment");
    }

    private void assertRequiresTechAccess(Class<?> clazz, String methodName) {
        Method target = null;
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(methodName)) {
                target = m;
                break;
            }
        }
        assertNotNull(target, "Method not found: " + methodName);
        PreAuthorize pre = target.getAnnotation(PreAuthorize.class);
        assertNotNull(pre, "@PreAuthorize missing on " + methodName);
        assertTrue(pre.value().contains("@techAccess."),
                "Expected @techAccess department guard on " + clazz.getSimpleName() + "." + methodName + ": " + pre.value());
    }

    private void assertHasCeo(Class<?> clazz, String methodName, boolean expectedAllowed) {
        Method target = null;
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(methodName)) {
                target = m;
                break;
            }
        }
        assertNotNull(target, "Method not found: " + methodName);
        PreAuthorize pre = target.getAnnotation(PreAuthorize.class);
        assertNotNull(pre, "@PreAuthorize missing on " + methodName);
        boolean containsCeo = pre.value().contains("'CEO'");
        assertEquals(expectedAllowed, containsCeo,
                "Unexpected CEO permission on " + clazz.getSimpleName() + "." + methodName + ": " + pre.value());
    }
}

