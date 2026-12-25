package com.hrm.admin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.hrm.common.entity.User;
import com.hrm.common.payroll.repository.SalaryHistoryRepository;
import com.hrm.common.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class HiredCompensationServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final UserRepository users = mock(UserRepository.class);
    private final SalaryHistoryRepository history = mock(SalaryHistoryRepository.class);
    private final HiredCompensationService service =
            new HiredCompensationService(jdbc, users, history, new ObjectMapper());

    @Test
    void copiesOfferSalaryAndMonthlyAllowances() {
        when(jdbc.queryForList(anyString(), eq(7L))).thenReturn(List.of(Map.of(
                "salary_type", "PROBATION", "base_salary", new BigDecimal("17000000.00"),
                "allowances_json", """
                        {"items":[{"type":"ALLOWANCE","unit":"VND_MONTH","amount":"1.500.000"},
                                  {"type":"ALLOWANCE","unit":"VND_MONTH","amount":500000}],"benefits":[]}""")));
        User user = User.builder().id(3L).build();

        service.applyToAccount(user, 7L);

        assertEquals(17_000_000d, user.getBaseSalary());
        assertEquals(2_000_000d, user.getAllowance());
        verify(history).save(any());
    }

    @Test
    void keepsSalaryAlreadySetOnAccount() {
        User user = User.builder().id(3L).baseSalary(20_000_000d).build();

        service.applyToAccount(user, 7L);

        assertEquals(20_000_000d, user.getBaseSalary());
        verifyNoInteractions(jdbc, history);
    }

    @Test
    void readsEveryStoredAllowanceShape() {
        assertEquals(700_000d, service.monthlyAllowance("{\"allowance\":700000}"));
        assertEquals(1_000_000d, service.monthlyAllowance("[{\"code\":\"LUNCH\",\"amount\":1000000}]"));
        assertEquals(0d, service.monthlyAllowance("{\"description\":\"100000\"}"));
        assertEquals(0d, service.monthlyAllowance(null));
    }
}
