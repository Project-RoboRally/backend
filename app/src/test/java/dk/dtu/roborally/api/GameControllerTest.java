package dk.dtu.roborally.api;

import dk.dtu.roborally.api.controllers.GameController;
import dk.dtu.roborally.engine.services.GameService;
import dk.dtu.roborally.engine.services.PresenceService;
import dk.dtu.roborally.engine.services.SessionService;
import dk.dtu.roborally.enums.CommandInstruction;
import dk.dtu.roborally.exceptions.game.GameNotFoundException;
import dk.dtu.roborally.models.User;
import dk.dtu.roborally.models.cards.ProgrammingCard;
import dk.dtu.roborally.repository.inmemory.InMemoryUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Tests that game actions take the user from the session token and map errors
 * to the right status codes.
 *
 * @author Elias, Matthias, Nicoleta
 */
@WebMvcTest(GameController.class)
@Import(GameControllerTest.Config.class)
class GameControllerTest {

	@TestConfiguration
	static class Config {
		@Bean
		InMemoryUserRepository userRepository() {
			return new InMemoryUserRepository();
		}

		@Bean
		SessionService sessionService(InMemoryUserRepository userRepository) {
			return new SessionService(userRepository);
		}

		@Bean
		GameService gameService() {
			return mock(GameService.class);
		}

		@Bean
		PresenceService presenceService() {
			return mock(PresenceService.class);
		}
	}

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private InMemoryUserRepository userRepository;

	@Autowired
	private SessionService sessionService;

	@Autowired
	private GameService gameService;

	private String aliceToken;

	@BeforeEach
	void setUp() {
		reset(gameService);
		User alice = userRepository.getByUsername("alice").orElseGet(() -> {
			User user = new User("alice");
			userRepository.add(user);
			return user;
		});
		aliceToken = sessionService.createSession(alice);
	}

	@Test
	void anActionWithoutATokenGives401() throws Exception {
		mockMvc.perform(post("/api/games/game1/upgrade/skip"))
				.andExpect(status().isUnauthorized());

		verifyNoInteractions(gameService);
	}

	@Test
	void theUserComesFromTheTokenNotFromTheBody() throws Exception {
		mockMvc.perform(
				post("/api/games/game1/choice").param("decisionId", "prompt1")
						.header("Authorization", "Bearer " + aliceToken)
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"bob\",\"choice\":\"LEFT\"}"))
				.andExpect(status().isNoContent());

		verify(gameService).makeChoice("game1", "alice", "LEFT", "prompt1");
	}

	@Test
	void draftPreservesEmptySlotsAndReturnsTheAuthenticatedPlayersHand()
			throws Exception {
		var registers = Arrays.asList(null, "RIGHT_TURN", null, null, null);
		when(gameService.saveProgramDraft("game1", "alice", 2, registers))
				.thenReturn(List
						.of(new ProgrammingCard(CommandInstruction.MOVE_1)));

		mockMvc.perform(post("/api/games/game1/program/draft")
				.header("Authorization", "Bearer " + aliceToken)
				.contentType(MediaType.APPLICATION_JSON).content(
						"""
								{"round":2,"registers":[null,"RIGHT_TURN",null,null,null]}
								"""))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].instruction").value("MOVE_1"));
	}

	@Test
	void anUnknownGameGives404() throws Exception {
		doThrow(new GameNotFoundException("missing")).when(gameService)
				.skipUpgrade("missing", "alice", null);

		mockMvc.perform(post("/api/games/missing/upgrade/skip")
				.header("Authorization", "Bearer " + aliceToken))
				.andExpect(status().isNotFound());
	}

	@Test
	void anExistingGameGives204() throws Exception {
		when(gameService.activePlayerNames("game1"))
				.thenReturn(List.of("alice"));
		mockMvc.perform(get("/api/games/game1").header("Authorization",
				"Bearer " + aliceToken)).andExpect(status().isNoContent());
	}

	@Test
	void aFormerPlayerCannotOpenTheGame() throws Exception {
		when(gameService.activePlayerNames("game1")).thenReturn(List.of("bob"));
		mockMvc.perform(get("/api/games/game1").header("Authorization",
				"Bearer " + aliceToken)).andExpect(status().isForbidden());
	}

	@Test
	void leavingUsesTheAuthenticatedPlayer() throws Exception {
		mockMvc.perform(post("/api/games/game1/leave")
				.header("Authorization", "Bearer " + aliceToken)
				.contentType("application/json")
				.content("{\"username\":\"bob\"}"))
				.andExpect(status().isNoContent());
		verify(gameService).leaveGame("game1", "alice");
	}

	@Test
	void checkingAGameWithoutATokenGives401() throws Exception {
		mockMvc.perform(get("/api/games/game1"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void checkingAMissingGameGives404() throws Exception {
		when(gameService.activePlayerNames("missing"))
				.thenThrow(new GameNotFoundException("missing"));

		mockMvc.perform(get("/api/games/missing").header("Authorization",
				"Bearer " + aliceToken)).andExpect(status().isNotFound());
	}
}
