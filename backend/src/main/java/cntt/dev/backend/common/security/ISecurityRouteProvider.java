package cntt.dev.backend.common.security;

import java.util.List;

public interface ISecurityRouteProvider {

    default List<EndpointRule> publicEndpoints() {
        return List.of();
    }

    default List<EndpointRule> roleProtectedEndpoints() {
        return List.of();
    }
}
