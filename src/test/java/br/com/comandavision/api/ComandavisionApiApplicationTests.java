package br.com.comandavision.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Disabled;
import org.springframework.boot.test.context.SpringBootTest;

@Disabled("Quarantined: unisolated context startup must never inherit production configuration")
@SpringBootTest
class ComandavisionApiApplicationTests {

	@Test
	void contextLoads() {
	}

}
