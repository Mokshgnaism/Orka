package com.Orka.docker;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LiveOutputTest {
    @Test
    void secretsAreNotShownEvenWhenTheyArriveInPieces() {
        LiveOutput live = new LiveOutput(List.of("s3cret", "s3cret-longer", "ab"));
        live.stdout("the token is s3c");
        live.stdout("ret-longer, the other s3cret, ab stays");
        assertThat(live.stdout()).isEqualTo("the token is ***, the other ***, ab stays");
        assertThat(live.withoutSecrets("exit s3cret")).isEqualTo("exit ***");
    }

    @Test
    void aSecretAtTheCutIsNotLeftInHalf() {
        LiveOutput live = new LiveOutput(List.of("s3cret-value"));
        live.stdout("x".repeat(100) + "s3cret-value" + "y".repeat(19_995));
        assertThat(live.stdout()).doesNotContain("value").endsWith("y").hasSize(20_000);
    }
}
