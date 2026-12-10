// 1. IBreachedPasswordClient.java
package cntt.dev.backend.user.internal.policy;

public interface IBreachedPasswordClient {
    boolean isBreached(String rawPassword);
}