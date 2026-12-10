package cntt.dev.backend.common.web;

import jakarta.servlet.http.HttpServletRequest;

public interface IClientContextResolver {
    ClientContext resolve(HttpServletRequest request);
}
