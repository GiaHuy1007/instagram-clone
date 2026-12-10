package cntt.dev.backend.common.exception;

import cntt.dev.backend.common.response.ApiResponse;
import cntt.dev.backend.common.web.CorrelationTraceFilter;
import jakarta.persistence.OptimisticLockException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.DefaultMessageSourceResolvable;
import org.springframework.core.MethodParameter;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.annotation.Validated;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class GlobalExceptionHandlerTest {

    private MockMvc mockMvc;
    private GlobalExceptionHandler handler;

    @BeforeEach
    void setUp() {
        handler = new GlobalExceptionHandler();
        mockMvc = MockMvcBuilders.standaloneSetup(new TestController())
                .addFilters(new CorrelationTraceFilter())
                .setControllerAdvice(handler)
                .build();
    }

    @Test
    void handlesDomain4xx5xxAndRateLimitedWithRetryAfterHeader() throws Exception {
        mockMvc.perform(get("/test/domain-4xx").header(CorrelationTraceFilter.TRACE_ID_HEADER, "trace-abc-123"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string(CorrelationTraceFilter.TRACE_ID_HEADER, "trace-abc-123"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
                .andExpect(jsonPath("$.message").value("Invalid input"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.errors").doesNotExist())
                .andExpect(jsonPath("$.traceId").value("trace-abc-123"))
                .andExpect(jsonPath("$.timestamp").exists());

        mockMvc.perform(get("/test/domain-429"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "45"))
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_RATE_LIMITED"));

        mockMvc.perform(get("/test/domain-5xx"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("DOWNSTREAM_UNAVAILABLE"))
                .andExpect(jsonPath("$.message").value("Downstream unavailable"))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void handlesMethodArgumentNotValidIncludingMultipleErrorsOnSameField() throws Exception {
        mockMvc.perform(post("/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.message").value("Validation failed"))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.errors", hasSize(2)))
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("password", "password")))
                .andExpect(jsonPath("$.errors[*].message", containsInAnyOrder(
                        "Password is required",
                        "Password must be at least 8 characters"
                )));
    }

    @Test
    void handlesBindExceptionTypeFailureWithoutLeakingJavaTypes() throws Exception {
        mockMvc.perform(get("/test/query-model").param("count", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("count"))
                .andExpect(jsonPath("$.errors[0].message").value("Invalid value"));
    }

    @Test
    void handlesHandlerMethodValidationForRequestParam() throws Exception {
        mockMvc.perform(get("/test/method-param").param("page", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("page"));
    }

    @Test
    void handlesHandlerMethodValidationForReturnValueAs500() throws Exception {
        Method method = TestController.class.getDeclaredMethod("methodParam", int.class);
        MethodParameter returnParam = new MethodParameter(method, -1);

        MethodValidationResult validationResult = MethodValidationResult.create(
                new TestController(),
                method,
                List.of(new ParameterValidationResult(
                        returnParam,
                        null,
                        List.of(new DefaultMessageSourceResolvable("Return value invalid")),
                        null,
                        null,
                        null,
                        null
                ))
        );
        HandlerMethodValidationException ex = new HandlerMethodValidationException(validationResult);

        ResponseEntity<ApiResponse<Void>> response = handler.handleHandlerMethodValidation(ex);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
        assertThat(response.getBody()).isNotNull();
        assertThat(response.getBody().success()).isFalse();
        assertThat(response.getBody().code()).isEqualTo("COMMON_INTERNAL_ERROR");
        assertThat(response.getBody().message()).isEqualTo("An unexpected error occurred");
        assertThat(response.getBody().errors()).isNull();
    }

    @Test
    void handlesConstraintViolationStrippingMethodPrefix() throws Exception {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();
            Method method = SampleService.class.getDeclaredMethod("process", String.class);
            Set<ConstraintViolation<SampleService>> violations =
                    validator.forExecutables().validateParameters(new SampleService(), method, new Object[]{""});

            ConstraintViolationException ex = new ConstraintViolationException(violations);
            ResponseEntity<ApiResponse<Void>> response = handler.handleConstraintViolation(ex);

            assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
            assertThat(response.getBody()).isNotNull();
            assertThat(response.getBody().code()).isEqualTo("COMMON_VALIDATION_ERROR");
            assertThat(response.getBody().errors()).isNotNull().hasSize(1);
            assertThat(response.getBody().errors().getFirst().field()).doesNotContain("process");
            assertThat(response.getBody().errors().getFirst().message()).isEqualTo("Token must not be blank");
        }
    }

    @Test
    void handlesMalformedJsonWithoutLeakingJacksonDetails() throws Exception {
        mockMvc.perform(post("/test/body")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"password\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST_BODY"))
                .andExpect(jsonPath("$.message").value("Malformed JSON request or invalid field format"))
                .andExpect(jsonPath("$.message", not(containsString("JsonParseException"))));
    }

    @Test
    void handlesMissingParamHeaderAndTypeMismatch() throws Exception {
        mockMvc.perform(get("/test/required-param"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_MISSING_PARAMETER"))
                .andExpect(jsonPath("$.message").value("Required request parameter 'code' is missing"));

        mockMvc.perform(get("/test/required-header"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_MISSING_HEADER"))
                .andExpect(jsonPath("$.message").value("Required request header 'X-Custom-Key' is missing"));

        mockMvc.perform(get("/test/type-mismatch").param("id", "abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COMMON_TYPE_MISMATCH"))
                .andExpect(jsonPath("$.message").value("Invalid value for parameter 'id'"))
                .andExpect(jsonPath("$.message", not(containsString("Long"))));
    }

    @Test
    void handlesNotFoundMethodNotAllowedUnsupportedMediaTypeAndNotAcceptable() throws Exception {
        mockMvc.perform(get("/test/no-resource"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"));

        mockMvc.perform(get("/test/post-only"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(header().exists(HttpHeaders.ALLOW))
                .andExpect(jsonPath("$.code").value("COMMON_METHOD_NOT_ALLOWED"));

        mockMvc.perform(post("/test/body")
                        .contentType(MediaType.TEXT_PLAIN)
                        .content("hello"))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.code").value("COMMON_UNSUPPORTED_MEDIA_TYPE"));

        mockMvc.perform(get("/test/json-only").accept(MediaType.APPLICATION_XML))
                .andExpect(status().isNotAcceptable());
    }

    @Test
    void handlesSecurityAndPersistenceExceptionsSafely() throws Exception {
        mockMvc.perform(get("/test/auth-error"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"));

        mockMvc.perform(get("/test/access-denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("COMMON_ACCESS_DENIED"))
                .andExpect(jsonPath("$.message").value("You do not have permission to perform this action"));

        mockMvc.perform(get("/test/optimistic-spring"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMON_OPTIMISTIC_LOCK_CONFLICT"));

        mockMvc.perform(get("/test/optimistic-jpa"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMON_OPTIMISTIC_LOCK_CONFLICT"));

        mockMvc.perform(get("/test/data-conflict"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COMMON_DATA_CONFLICT"))
                .andExpect(jsonPath("$.message").value("Data conflict occurred"))
                .andExpect(jsonPath("$.message", not(containsString("uq_users_email"))));
    }

    @Test
    void handlesResponseStatusAndUnhandledExceptionsSafely() throws Exception {
        mockMvc.perform(get("/test/response-status-404"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("COMMON_RESOURCE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Order missing"));

        mockMvc.perform(get("/test/response-status-500"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.message", not(containsString("internal secret"))));

        mockMvc.perform(get("/test/unhandled"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("COMMON_INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.message", not(containsString("secret-db-password"))));
    }

    record BodyRequest(
            @NotBlank(message = "Password is required")
            @Size(min = 8, message = "Password must be at least 8 characters")
            String password
    ) {
    }

    static class QueryModel {
        private Integer count;

        public Integer getCount() {
            return count;
        }

        public void setCount(Integer count) {
            this.count = count;
        }
    }

    @Validated
    static class SampleService {
        public void process(@NotBlank(message = "Token must not be blank") String token) {
        }
    }

    @RestController
    @RequestMapping("/test")
    static class TestController {

        @GetMapping(value = "/json-only", produces = MediaType.APPLICATION_JSON_VALUE)
        public ApiResponse<Void> jsonOnly() {
            return ApiResponse.ok();
        }

        @GetMapping("/domain-4xx")
        public ApiResponse<Void> domain4xx() {
            throw new CommonException(CommonErrorCode.INVALID_REQUEST, "Invalid input");
        }

        @GetMapping("/domain-429")
        public ApiResponse<Void> domain429() {
            throw new CommonException(
                    CommonErrorCode.RATE_LIMITED,
                    CommonErrorCode.RATE_LIMITED.getDefaultMessage(),
                    Map.of(GlobalExceptionHandler.RETRY_AFTER_METADATA_KEY, 45L)
            );
        }

        @GetMapping("/domain-5xx")
        public ApiResponse<Void> domain5xx() {
            IErrorCode unavailable = new IErrorCode() {
                @Override
                public String getCode() {
                    return "DOWNSTREAM_UNAVAILABLE";
                }

                @Override
                public HttpStatus getHttpStatus() {
                    return HttpStatus.SERVICE_UNAVAILABLE;
                }

                @Override
                public String getDefaultMessage() {
                    return "Downstream unavailable";
                }
            };
            throw new BaseDomainException(unavailable) {
            };
        }

        @PostMapping("/body")
        public ApiResponse<Void> body(@Valid @RequestBody BodyRequest request) {
            return ApiResponse.ok();
        }

        @GetMapping("/query-model")
        public ApiResponse<Void> queryModel(@ModelAttribute QueryModel model) {
            return ApiResponse.ok();
        }

        @GetMapping("/method-param")
        public ApiResponse<Void> methodParam(@RequestParam @Min(1) int page) {
            return ApiResponse.ok();
        }

        @GetMapping("/required-param")
        public ApiResponse<Void> requiredParam(@RequestParam String code) {
            return ApiResponse.ok();
        }

        @GetMapping("/required-header")
        public ApiResponse<Void> requiredHeader(@RequestHeader("X-Custom-Key") String customKey) {
            return ApiResponse.ok();
        }

        @GetMapping("/type-mismatch")
        public ApiResponse<Void> typeMismatch(@RequestParam Long id) {
            return ApiResponse.ok();
        }

        @GetMapping("/no-resource")
        public ApiResponse<Void> noResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "/missing", "missing");
        }

        @PostMapping("/post-only")
        public ApiResponse<Void> postOnly() {
            return ApiResponse.ok();
        }

        @GetMapping("/auth-error")
        public ApiResponse<Void> authError() {
            throw new BadCredentialsException("bad creds");
        }

        @GetMapping("/access-denied")
        public ApiResponse<Void> accessDenied() {
            throw new AuthorizationDeniedException("denied");
        }

        @GetMapping("/optimistic-spring")
        public ApiResponse<Void> optimisticSpring() {
            throw new OptimisticLockingFailureException("version mismatch");
        }

        @GetMapping("/optimistic-jpa")
        public ApiResponse<Void> optimisticJpa() {
            throw new OptimisticLockException("jpa version mismatch");
        }

        @GetMapping("/data-conflict")
        public ApiResponse<Void> dataConflict() {
            throw new DataIntegrityViolationException("ERROR: duplicate key value violates unique constraint \"uq_users_email\"");
        }

        @GetMapping("/response-status-404")
        public ApiResponse<Void> responseStatus404() {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order missing");
        }

        @GetMapping("/response-status-500")
        public ApiResponse<Void> responseStatus500() {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "internal secret");
        }

        @GetMapping("/unhandled")
        public ApiResponse<Void> unhandled() {
            throw new RuntimeException("secret-db-password");
        }
    }
}
