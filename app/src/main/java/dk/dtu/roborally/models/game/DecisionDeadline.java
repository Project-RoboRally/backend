package dk.dtu.roborally.models.game;

import java.time.Instant;
import java.util.UUID;

/**
 * Identifies an upgrade turn or activation choice and when it expires.
 *
 * @author Matthias
 */
public record DecisionDeadline(String id, Instant endsAt) {
	public DecisionDeadline(Instant endsAt) {
		this(UUID.randomUUID().toString(), endsAt);
	}
}
