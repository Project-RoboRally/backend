package dk.dtu.roborally.api;

import dk.dtu.roborally.api.controllers.AuthController;
import dk.dtu.roborally.engine.services.LoginAttemptService;
import dk.dtu.roborally.engine.services.UserService;
import dk.dtu.roborally.repository.inmemory.InMemoryUserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import dk.dtu.roborally.engine.services.SessionService;
import dk.dtu.roborally.repository.UserRepository;
import com.jayway.jsonpath.JsonPath;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.emptyOrNullString;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
/**
 * @author Nicoleta
 */

@WebMvcTest(AuthController.class)
@Import(AuthControllerTest.Config.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class AuthControllerTest {

	@TestConfiguration
	static class Config {
		@Bean
		UserRepository userRepository() {
			return new InMemoryUserRepository();
		}

		@Bean
		UserService userService(UserRepository userRepository) {
			return new UserService(userRepository, new BCryptPasswordEncoder());
		}

		@Bean
		SessionService sessionService(UserRepository userRepository) {
			return new SessionService(userRepository);
		}

		@Bean
		LoginAttemptService loginAttemptService() {
			return new LoginAttemptService();
		}
	}

	@Autowired
	private MockMvc mockMvc;

	private ResultActions login(String username, String password)
			throws Exception {
		return mockMvc.perform(
				post("/api/login").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"" + username
								+ "\",\"password\":\"" + password + "\"}"));
	}

	private ResultActions signUp(String username, String password)
			throws Exception {
		return mockMvc.perform(
				post("/api/register").contentType(MediaType.APPLICATION_JSON)
						.content("{\"username\":\"" + username
								+ "\",\"password\":\"" + password + "\"}"));
	}

	@Test
	void loginWithAnUnknownUsernameGives401AndCreatesNoAccount()
			throws Exception {
		login("alice", "password123").andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.error")
						.value("No account with that username"));

		// Still unknown: the failed login did not create the account.
		login("alice", "password123").andExpect(status().isUnauthorized());
	}

	@Test
	void signUpCreatesTheAccountAndLogsIn() throws Exception {
		String body = signUp("alice", "password123")
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.username").value("alice")).andReturn()
				.getResponse().getContentAsString();
		String token = JsonPath.read(body, "$.token");

		mockMvc.perform(
				get("/api/session").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk());
	}

	@Test
	void signUpWithATakenUsernameGives409() throws Exception {
		signUp("alice", "password123");

		signUp("alice", "otherpassword").andExpect(status().isConflict());
	}

	@Test
	void loginAfterSignUpWorks() throws Exception {
		signUp("alice", "password123");

		login("alice", "password123").andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value("alice"));
	}

	@Test
	void loginWithTheWrongPasswordGives401() throws Exception {
		signUp("alice", "password123");

		login("alice", "wrong-password").andExpect(status().isUnauthorized());
	}

	@Test
	void signUpWithAShortPasswordGives400() throws Exception {
		signUp("alice", "short").andExpect(status().isBadRequest());
	}

	@Test
	void loginWithoutABodyGives400() throws Exception {
		mockMvc.perform(post("/api/login")).andExpect(status().isBadRequest());
	}

	private String tokenFor(String username, String password) throws Exception {
		String body = signUp(username, password).andReturn().getResponse()
				.getContentAsString();
		return JsonPath.read(body, "$.token");
	}

	@Test
	void loginReturnsAToken() throws Exception {
		signUp("alice", "password123");
		login("alice", "password123").andExpect(status().isOk())
				.andExpect(jsonPath("$.token", not(emptyOrNullString())));
	}

	@Test
	void sessionWithAValidTokenReturnsTheUser() throws Exception {
		String token = tokenFor("alice", "password123");

		mockMvc.perform(
				get("/api/session").header("Authorization", "Bearer " + token))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.username").value("alice"));
	}

	@Test
	void sessionWithoutATokenGives401() throws Exception {
		mockMvc.perform(get("/api/session"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void sessionWithAMadeUpTokenGives401() throws Exception {
		mockMvc.perform(
				get("/api/session").header("Authorization", "Bearer made-up"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void afterLogoutTheTokenNoLongerWorks() throws Exception {
		String token = tokenFor("alice", "password123");

		mockMvc.perform(
				post("/api/logout").header("Authorization", "Bearer " + token))
				.andExpect(status().isNoContent());

		mockMvc.perform(
				get("/api/session").header("Authorization", "Bearer " + token))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void tooManyWrongPasswordsGive429EvenWithTheRightPassword()
			throws Exception {
		signUp("alice", "password123");
		for (int i = 0; i < 5; i++) {
			login("alice", "wrong-password")
					.andExpect(status().isUnauthorized());
		}

		login("alice", "password123").andExpect(status().isTooManyRequests());
	}
}
