package dk.dtu.roborally.models.game;

import java.time.Instant;
import java.util.UUID;

/**
 * Identifies an upgrade turn or activation choice and when it expires.
 *
 * @author Matthias
 */
public record DecisionDeadline(String id, Instant startsAt, Instant endsAt) {
	public DecisionDeadline(Instant startsAt, Instant endsAt) {
		this(UUID.randomUUID().toString(), startsAt, endsAt);
	}
}
