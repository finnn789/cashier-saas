package org.lite.project.cashiersaas.controller;

import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import lombok.RequiredArgsConstructor;
import org.lite.project.cashiersaas.dto.request.identity.ChangePasswordRequest;
import org.lite.project.cashiersaas.dto.request.identity.LoginRequest;
import org.lite.project.cashiersaas.dto.request.identity.RegisterUserRequest;
import org.lite.project.cashiersaas.dto.request.identity.SelectMerchantRequest;
import org.lite.project.cashiersaas.component.AccountPrincipal;
import org.lite.project.cashiersaas.component.PlatformPrincipal;
import org.lite.project.cashiersaas.component.TenantPrincipal;
import org.lite.project.cashiersaas.component.RefreshCookieService;
import org.lite.project.cashiersaas.dto.response.identity.LoginResponse;
import org.lite.project.cashiersaas.dto.response.identity.MerchantOutletChoiceResponse;
import org.lite.project.cashiersaas.dto.response.identity.RegisterUserResponse;
import org.lite.project.cashiersaas.exception.runtime.AuthenticationRequiredException;
import org.lite.project.cashiersaas.service.AccountPasswordService;
import org.lite.project.cashiersaas.service.LoginService;
import org.lite.project.cashiersaas.service.AuthSessionService;
import org.lite.project.cashiersaas.service.RegisterService;
import org.lite.project.cashiersaas.shared.AuthenticationConstants;
import org.lite.project.cashiersaas.shared.response.ApiResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.web.csrf.CsrfToken;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final LoginService loginService;
    private final RegisterService registerService;
    private final AuthSessionService authSessionService;
    private final AccountPasswordService accountPasswordService;
    private final RefreshCookieService refreshCookieService;

    @PostMapping("/login")
    @SecurityRequirements
    public ApiResponse<LoginResponse> login(@Valid @RequestBody LoginRequest request, HttpServletResponse httpResponse) {
        LoginResponse response = loginService.login(request);
        refreshCookieService.set(httpResponse, response.getRefreshToken());
        return ApiResponse.success("Login berhasil.", response);
    }

    @PostMapping("/register")
    @SecurityRequirements
    public ApiResponse<RegisterUserResponse> register(@Valid @RequestBody RegisterUserRequest request,
                                                       HttpServletResponse httpResponse) {
        RegisterUserResponse response = registerService.register(request);
        refreshCookieService.set(httpResponse, response.getRefreshToken());
        return ApiResponse.created("Registrasi akun berhasil.", response);
    }

    @PostMapping("/select-merchant")
    public ApiResponse<LoginResponse> selectMerchant(@AuthenticationPrincipal AccountPrincipal account,
                                                      @AuthenticationPrincipal TenantPrincipal tenant,
                                                      @Valid @RequestBody SelectMerchantRequest request) {
        UUID userId;
        UUID sessionId;
        if (account != null) {
            userId = account.getUserId();
            sessionId = account.getSessionId();
        } else if (tenant != null) {
            userId = tenant.getUserId();
            sessionId = tenant.getSessionId();
        } else {
            throw new AuthenticationRequiredException();
        }
        return ApiResponse.success("Merchant dan outlet dipilih.",
                loginService.selectMerchant(userId, sessionId, request.getTenantId(), request.getOutletId()));
    }

    @PostMapping("/platform")
    public ApiResponse<LoginResponse> platform(@AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success("Sesi superadmin dimulai.", loginService.startPlatformSession(principal));
    }

    /** Any authenticated caller: exactly one of the three principals is non-null (the resolver returns null on a type mismatch). */
    @PostMapping("/password")
    public ApiResponse<Void> changePassword(@AuthenticationPrincipal AccountPrincipal account,
                                            @AuthenticationPrincipal TenantPrincipal tenant,
                                            @AuthenticationPrincipal PlatformPrincipal platform,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        if (account != null) {
            accountPasswordService.change(account.getUserId(), account.getSessionId(), request);
        } else if (platform != null) {
            accountPasswordService.change(platform.getUserId(), platform.getSessionId(), request);
        } else {
            accountPasswordService.change(tenant.getUserId(), tenant.getSessionId(), request);
        }
        return ApiResponse.success("Password diperbarui.", null);
    }

    @GetMapping("/outlets")
    public ApiResponse<List<MerchantOutletChoiceResponse>> outlets(@AuthenticationPrincipal AccountPrincipal account,
                                                                   @AuthenticationPrincipal TenantPrincipal tenant) {
        UUID userId;
        if (account != null) {
            userId = account.getUserId();
        } else if (tenant != null) {
            userId = tenant.getUserId();
        } else {
            throw new AuthenticationRequiredException();
        }
        return ApiResponse.success("Outlet yang dapat diakses berhasil diambil.", loginService.listChoices(userId));
    }

    @GetMapping("/csrf")
    @SecurityRequirements
    public ApiResponse<String> csrf(CsrfToken csrfToken) {
        return ApiResponse.success("CSRF token tersedia.", csrfToken.getToken());
    }

    @PostMapping("/refresh")
    @SecurityRequirements
    public ApiResponse<LoginResponse> refresh(
            @CookieValue(value = RefreshCookieService.NAME, required = false) String refreshToken,
            HttpServletResponse httpResponse) {
        AuthSessionService.IssuedTokens tokens = authSessionService.refresh(refreshToken);
        refreshCookieService.set(httpResponse, tokens.getRefreshToken());
        LoginResponse response = new LoginResponse();
        response.setAccessToken(tokens.getAccessToken());
        response.setTokenType(AuthenticationConstants.BEARER_SCHEME);
        response.setExpiresAt(tokens.getExpiresAt());
        response.setTenantId(tokens.getTenantId());
        response.setOutletId(tokens.getOutletId());
        response.setRole(tokens.getRole());
        response.setNextStep(tokens.getNextStep());
        return ApiResponse.success("Sesi diperbarui.", response);
    }

    @PostMapping("/logout")
    @SecurityRequirements
    public ApiResponse<String> logout(
            @CookieValue(value = RefreshCookieService.NAME, required = false) String refreshToken,
            HttpServletResponse httpResponse) {
        authSessionService.logout(refreshToken);
        refreshCookieService.clear(httpResponse);
        return ApiResponse.success("Logout berhasil.", "LOGGED_OUT");
    }
}
