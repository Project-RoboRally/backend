package dk.dtu.roborally.api.dto;

import java.util.List;

/**
 * The five register slots for a specific round. Null represents an empty slot.
 *
 * @author Matthias
 */
public record ProgramDraftDTO(int round, List<String> registers) {
}
