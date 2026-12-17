package dk.dtu.roborally.api.controllers;

import dk.dtu.roborally.api.dto.*;
import dk.dtu.roborally.engine.services.GameService;
import dk.dtu.roborally.engine.services.PresenceService;
import dk.dtu.roborally.engine.services.SessionService;
import dk.dtu.roborally.exceptions.auth.LoginException;
import dk.dtu.roborally.exceptions.game.GameNotFoundException;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.websocket.dto.CardDTO;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Handles the decisions a player makes during a running game: programming,
 * upgrades, putting cards back, and choices during activation.
 *
 * @author Nicoleta, Elias, Sebastian, Matthias
 */

@RestController
@RequestMapping("/api/games")
public class GameController {
	private final GameService gameService;
	private final PresenceService presenceService;
	private final SessionService sessionService;

	public GameController(GameService gameService,
			PresenceService presenceService, SessionService sessionService) {
		this.gameService = gameService;
		this.presenceService = presenceService;
		this.sessionService = sessionService;
	}

	private String currentUsername(String authorization) {
		return sessionService
				.findUser(SessionService.tokenFromHeader(authorization))
				.map(User::getUsername)
				.orElseThrow(() -> new LoginException("Not logged in"));
	}

	// lets the game page tell "this game does not exist" apart from "still
	// loading": 204 if the game exists, 404 otherwise.
	@GetMapping("/{id}")
	public ResponseEntity<Void> gameExists(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization) {
		String username = currentUsername(authorization);
		if (!gameService.activePlayerNames(id).contains(username)) {
			return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
		}
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/leave")
	public ResponseEntity<Void> leaveGame(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization) {
		gameService.leaveGame(id, currentUsername(authorization));
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/program")
	public ResponseEntity<ProgramResultDTO> program(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody ProgramDTO payload) {
		return ResponseEntity
				.ok(new ProgramResultDTO(gameService.submitProgram(id,
						currentUsername(authorization), payload.registers())));
	}

	@PostMapping("/{id}/register/place")
	public ResponseEntity<Void> placeCard(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody PlaceCardDTO payload) {
		gameService.placeCard(id, currentUsername(authorization),
				payload.register(), payload.card());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/program/draft")
	public ResponseEntity<List<CardDTO>> saveProgramDraft(
			@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody ProgramDraftDTO payload) {
		return ResponseEntity.ok(gameService
				.saveProgramDraft(id, currentUsername(authorization),
						payload.round(), payload.registers())
				.stream().map(CardDTO::from).toList());
	}

	@PostMapping("/{id}/register/remove")
	public ResponseEntity<Void> removeCard(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody RemoveCardDTO payload) {
		gameService.removeCard(id, currentUsername(authorization),
				payload.register());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/upgrade/buy")
	public ResponseEntity<Void> buyUpgrade(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(required = false) String decisionId,
			@RequestBody BuyUpgradeDTO payload) {
		gameService.buyUpgrade(id, currentUsername(authorization),
				payload.upgrade(), payload.replace(), decisionId);
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/upgrade/skip")
	public ResponseEntity<Void> skipUpgrade(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(required = false) String decisionId) {
		gameService.skipUpgrade(id, currentUsername(authorization), decisionId);
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/upgrade/use")
	public ResponseEntity<Void> useUpgrade(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody UseUpgradeDTO payload) {
		gameService.useUpgrade(id, currentUsername(authorization),
				payload.upgrade(), payload.cards());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/hand/put-back")
	public ResponseEntity<Void> putBackCards(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody PutBackCardsDTO payload) {
		gameService.putBackCards(id, currentUsername(authorization),
				payload.cards());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/kick-vote")
	public ResponseEntity<Void> startKickVote(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody KickTargetDTO payload) {
		presenceService.startKickVote(id, currentUsername(authorization),
				payload.username());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/kick-vote/ballot")
	public ResponseEntity<Void> voteOnKick(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody KickBallotDTO payload) {
		presenceService.voteOnKick(id, currentUsername(authorization),
				payload.yes());
		return ResponseEntity.noContent().build();
	}

	@PostMapping("/{id}/choice")
	public ResponseEntity<Void> makeChoice(@PathVariable String id,
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(required = false) String decisionId,
			@RequestBody MakeChoiceDTO payload) {
		gameService.makeChoice(id, currentUsername(authorization),
				payload.choice(), decisionId);
		return ResponseEntity.noContent().build();
	}

	@ExceptionHandler(LoginException.class)
	public ResponseEntity<Map<String, String>> handleNotLoggedIn(
			LoginException ex) {
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(GameNotFoundException.class)
	public ResponseEntity<Map<String, String>> handleNotFound(
			GameNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(IllegalStateException.class)
	public ResponseEntity<Map<String, String>> handleIllegalState(
			IllegalStateException ex) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(Map.of("error", ex.getMessage()));
	}

	@ExceptionHandler(IllegalArgumentException.class)
	public ResponseEntity<Map<String, String>> handleIllegalArgument(
			IllegalArgumentException ex) {
		return ResponseEntity.badRequest()
				.body(Map.of("error", ex.getMessage()));
	}
}
