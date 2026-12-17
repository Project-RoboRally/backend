package dk.dtu.roborally.api.dto;

import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.lobby.GameLobby;

import java.util.List;

/**
 * Represents lobby information and its players. {@code gameId} is null until
 * the owner has started the game; once set, clients should navigate to that
 * game.
 *
 * @author Nicoleta, August, Elias, Matthias
 */

public record LobbyDTO(String id, String name, List<String> users,
		String createdBy, List<LobbyMemberDTO> members,
		List<String> kickedUsers, String gameId, boolean started,
		String boardId, String boardName, int userAmountAllowed,
		boolean rematch) {

	public static LobbyDTO from(GameLobby lobby) {
		return from(lobby, lobby.getUsersInLobby().stream()
				.map(User::getUsername).toList());
	}

	public static LobbyDTO from(GameLobby lobby, List<String> usernames) {
		String createdBy = lobby.getLobbyOwner() == null
				? null
				: lobby.getLobbyOwner().getUsername();
		String ownerId = lobby.getLobbyOwner() == null
				? null
				: lobby.getLobbyOwner().getId();
		List<LobbyMemberDTO> members = lobby.getMembers().stream().filter(
				member -> usernames.contains(member.user().getUsername()))
				.map(member -> LobbyMemberDTO.from(member, ownerId)).toList();
		List<String> kickedUsers = lobby.getKickedUsers().stream()
				.map(User::getUsername).toList();
		return new LobbyDTO(lobby.getLobbyId(), lobby.getLobbyName(), usernames,
				createdBy, members, kickedUsers, lobby.getGameId(),
				lobby.isGameStarted(), lobby.getBoard().id(),
				lobby.getBoard().name(), lobby.getUserAmountAllowed(),
				lobby.rematchSource().isPresent());
	}
}
