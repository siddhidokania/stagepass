package com.stagepass.security;

import java.util.UUID;

/** The principal placed in the SecurityContext for a request carrying a valid JWT. */
public record AuthenticatedUser(UUID id, String email) {
}
