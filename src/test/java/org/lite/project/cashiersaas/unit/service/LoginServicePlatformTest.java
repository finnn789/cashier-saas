package org.lite.project.cashiersaas.unit.service;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.lite.project.cashiersaas.component.AccountPrincipal;
import org.lite.project.cashiersaas.dto.MerchantOutletChoiceProjection;
import org.lite.project.cashiersaas.dto.request.identity.LoginRequest;
import org.lite.project.cashiersaas.dto.response.identity.LoginResponse;
import org.lite.project.cashiersaas.dto.response.identity.MerchantOutletChoiceResponse;
import org.lite.project.cashiersaas.entity.shared.billing.BusinessTypeEntity;
import org.lite.project.cashiersaas.entity.shared.billing.SubscriptionEntity;
import org.lite.project.cashiersaas.entity.shared.identity.StaffUserEntity;
import org.lite.project.cashiersaas.entity.shared.identity.TenantMembershipEntity;
import org.lite.project.cashiersaas.entity.shared.merchant.OutletEntity;
import org.lite.project.cashiersaas.entity.shared.merchant.TenantEntity;
import org.lite.project.cashiersaas.enums.Role;
import org.lite.project.cashiersaas.exception.runtime.InvalidCredentialsException;
import org.lite.project.cashiersaas.exception.runtime.ResourceNotFoundException;
import org.lite.project.cashiersaas.shared.StatusConstants;
import org.lite.project.cashiersaas.repository.MembershipOutletAccessRepository;
import org.lite.project.cashiersaas.repository.MerchantSelectionRepository;
import org.lite.project.cashiersaas.repository.StaffUserRepository;
import org.lite.project.cashiersaas.repository.SubscriptionRepository;
import org.lite.project.cashiersaas.service.AuthSessionService;
import org.lite.project.cashiersaas.service.AuthSessionService.IssuedTokens;
import org.lite.project.cashiersaas.service.LoginService;
import org.lite.project.cashiersaas.service.PlanEntitlementService;
import org.mockito.InOrder;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** Only the platform additions of LoginService: the SUPERADMIN entry and the platformAdmin flag on login. */
@Tag("unit")
@ExtendWith(MockitoExtension.class)
class LoginServicePlatformTest {
    private final AccountPrincipal principal = new AccountPrincipal(UUID.randomUUID(), "admin@example.com", UUID.randomUUID());

    @Mock
    private StaffUserRepository staffUserRepository;
    @Mock
    private MembershipOutletAccessRepository accessRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private AuthSessionService authSessionService;
    @Mock
    private MerchantSelectionRepository merchantSelectionRepository;
    @Mock
    private SubscriptionRepository subscriptionRepository;
    @Mock
    private PlanEntitlementService planEntitlementService;
    @InjectMocks
    private LoginService service;

    @Test
    void startPlatformSessionIssuesAPlatformTokenForAnActiveAdmin() {
        StaffUserEntity admin = user(true, true);
        IssuedTokens tokens = new IssuedTokens("platform-token", Instant.now().plusSeconds(600), null, "PLATFORM", null, null,
                Role.SUPERADMIN);
        when(staffUserRepository.findById(principal.getUserId())).thenReturn(Optional.of(admin));
        when(authSessionService.issuePlatform(principal, admin)).thenReturn(tokens);

        LoginResponse response = service.startPlatformSession(principal);

        assertEquals("platform-token", response.getAccessToken());
        assertEquals("PLATFORM", response.getNextStep());
        assertEquals(Role.SUPERADMIN, response.getRole());
        assertTrue(response.isPlatformAdmin());
    }

    @ParameterizedTest
    @CsvSource({"false,true", "true,false", "false,false"})
    void startPlatformSessionReturns404ForAnInactiveOrNonAdminAccountAndIssuesNothing(boolean active, boolean platformAdmin) {
        when(staffUserRepository.findById(principal.getUserId())).thenReturn(Optional.of(user(active, platformAdmin)));

        assertThrows(ResourceNotFoundException.class, () -> service.startPlatformSession(principal));

        verifyNoInteractions(authSessionService);
    }

    @ParameterizedTest
    @CsvSource({"true,true", "false,false"})
    void loginReportsThePlatformAdminFlagOfTheUser(boolean platformAdmin, boolean expected) {
        StaffUserEntity user = user(true, platformAdmin);
        LoginRequest request = new LoginRequest();
        request.setEmail(" Admin@Example.com ");
        request.setPassword("secret");
        when(staffUserRepository.findByNormalizedEmail("admin@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
        when(authSessionService.start(user)).thenReturn(new IssuedTokens("access", Instant.now(), "refresh", "SELECT_MERCHANT",
                null, null, null));

        LoginResponse response = service.login(request);

        assertEquals(expected, response.isPlatformAdmin());
    }

    @Test
    void loginRejectsUnknownEmailWithoutCheckingPasswordOrStartingSession() {
        LoginRequest request = new LoginRequest();
        request.setEmail(" Missing@Example.com ");
        request.setPassword("secret");
        when(staffUserRepository.findByNormalizedEmail("missing@example.com")).thenReturn(Optional.empty());

        assertThrows(InvalidCredentialsException.class, () -> service.login(request));

        verifyNoInteractions(passwordEncoder, authSessionService);
    }

    @Test
    void loginRejectsDisabledAccountWithoutCheckingPasswordOrStartingSession() {
        StaffUserEntity disabledUser = user(true, false);
        ReflectionTestUtils.setField(disabledUser, "status", StatusConstants.DISABLED);
        LoginRequest request = new LoginRequest();
        request.setEmail("admin@example.com");
        request.setPassword("secret");
        when(staffUserRepository.findByNormalizedEmail("admin@example.com")).thenReturn(Optional.of(disabledUser));

        assertThrows(InvalidCredentialsException.class, () -> service.login(request));

        verifyNoInteractions(passwordEncoder, authSessionService);
    }

    @Test
    void loginRejectsWrongPasswordWithoutStartingSession() {
        StaffUserEntity user = user(true, false);
        LoginRequest request = new LoginRequest();
        request.setEmail("admin@example.com");
        request.setPassword("wrong");
        when(staffUserRepository.findByNormalizedEmail("admin@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "hash")).thenReturn(false);

        assertThrows(InvalidCredentialsException.class, () -> service.login(request));

        verifyNoInteractions(authSessionService);
    }

    @Test
    void loginLooksUpUserVerifiesPasswordThenStartsSessionInOrder() {
        StaffUserEntity user = user(true, false);
        LoginRequest request = new LoginRequest();
        request.setEmail(" Admin@Example.com ");
        request.setPassword("secret");
        when(staffUserRepository.findByNormalizedEmail("admin@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("secret", "hash")).thenReturn(true);
        when(authSessionService.start(user)).thenReturn(new IssuedTokens("access", Instant.now(), "refresh",
                "SELECT_MERCHANT_OUTLET", null, null, null));

        service.login(request);

        InOrder order = inOrder(staffUserRepository, passwordEncoder, authSessionService);
        order.verify(staffUserRepository).findByNormalizedEmail("admin@example.com");
        order.verify(passwordEncoder).matches("secret", "hash");
        order.verify(authSessionService).start(user);
    }

    @Test
    void listChoicesByUserIdFiltersOutletsUsingUsableOutletIds() {
        UUID userId = UUID.randomUUID();
        StaffUserEntity activeUser = user(true, false);
        ReflectionTestUtils.setField(activeUser, "id", userId);
        UUID tenantId = UUID.randomUUID();
        UUID usableOutletId = UUID.randomUUID();
        UUID overAllowanceOutletId = UUID.randomUUID();
        MerchantOutletChoiceProjection usableChoice = new MerchantOutletChoiceProjection(
                tenantId, "Kedai Mbo", usableOutletId, "Outlet Utama", Role.OWNERMERCHANT);
        MerchantOutletChoiceProjection blockedChoice = new MerchantOutletChoiceProjection(
                tenantId, "Kedai Mbo", overAllowanceOutletId, "Outlet Cadangan", Role.OWNERMERCHANT);

        when(staffUserRepository.findById(userId)).thenReturn(Optional.of(activeUser));
        when(accessRepository.listActiveChoices(eq(userId), any())).thenReturn(List.of(usableChoice, blockedChoice));
        when(planEntitlementService.usableOutletIds(eq(tenantId), any())).thenReturn(List.of(usableOutletId));

        List<MerchantOutletChoiceResponse> choices = service.listChoices(userId);

        assertEquals(1, choices.size());
        assertEquals(tenantId, choices.get(0).getTenantId());
        assertEquals(usableOutletId, choices.get(0).getOutletId());
        assertEquals("Outlet Utama", choices.get(0).getOutletName());
        assertEquals(Role.OWNERMERCHANT, choices.get(0).getRole());
    }

    @Test
    void selectMerchantByUserIdAndSessionIdIssuesScopedLoginResponse() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        UUID outletId = UUID.randomUUID();
        StaffUserEntity activeUser = user(true, false);
        ReflectionTestUtils.setField(activeUser, "id", userId);
        BusinessTypeEntity businessType = new BusinessTypeEntity();
        ReflectionTestUtils.setField(businessType, "code", "FNB");
        ReflectionTestUtils.setField(businessType, "active", true);
        TenantEntity tenant = new TenantEntity();
        ReflectionTestUtils.setField(tenant, "id", tenantId);
        ReflectionTestUtils.setField(tenant, "businessType", businessType);
        OutletEntity outlet = OutletEntity.open(tenant, "Outlet Utama", "Asia/Jakarta", "Jl. Merdeka 1", "08123456789");
        ReflectionTestUtils.setField(outlet, "id", outletId);
        TenantMembershipEntity membership = TenantMembershipEntity.grantOwner(activeUser, tenant);
        List<SubscriptionEntity> activeRows = List.of(SubscriptionEntity.activateFreeTier(tenant));
        IssuedTokens issued = new IssuedTokens("scoped-access-token", Instant.now().plusSeconds(600), null,
                "OPERATE", tenantId, outletId, Role.OWNERMERCHANT);

        when(merchantSelectionRepository.findAccessible(userId, tenantId, outletId))
                .thenReturn(Optional.of(new MerchantSelectionRepository.Selection(membership, outlet)));
        doNothing().when(planEntitlementService).requireOutletUsable(eq(tenantId), eq(outletId), any());
        when(subscriptionRepository.findActiveAt(eq(tenantId), any())).thenReturn(activeRows);
        when(authSessionService.selectMerchant(eq(userId), eq(sessionId), any(), any(), any())).thenReturn(issued);

        LoginResponse response = service.selectMerchant(userId, sessionId, tenantId, outletId);

        assertEquals("OPERATE", response.getNextStep());
        assertEquals(tenantId, response.getTenantId());
        assertEquals(outletId, response.getOutletId());
        assertEquals("scoped-access-token", response.getAccessToken());
        verify(planEntitlementService).requireOutletUsable(eq(tenantId), eq(outletId), any());
    }

    private StaffUserEntity user(boolean active, boolean platformAdmin) {
        StaffUserEntity user = active
                ? StaffUserEntity.createCashier("admin@example.com", "hash", "Admin", null)
                : StaffUserEntity.registerWithPassword("admin@example.com", "hash", "Admin", null);
        ReflectionTestUtils.setField(user, "platformAdmin", platformAdmin);
        return user;
    }
}
