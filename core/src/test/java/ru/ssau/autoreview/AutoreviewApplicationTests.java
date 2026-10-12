package ru.ssau.autoreview;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@Tag("postgres")
@ActiveProfiles("test")
class AutoreviewApplicationTests {

	@Test
	void contextLoads() {
	}

}
