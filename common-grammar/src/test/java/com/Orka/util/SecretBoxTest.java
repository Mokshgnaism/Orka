package com.Orka.util;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SecretBoxTest {
    private final SecretBox box = new SecretBox("a key for tests that is long enough to be one");

    @Test
    void onlyTheSameKeyOwnerAndNameOpenIt() {
        String sealed = box.seal("ann", "TOKEN", "s3cret \u00e9");
        assertThat(sealed).doesNotContain("s3cret").isNotEqualTo(box.seal("ann", "TOKEN", "s3cret \u00e9"));
        assertThat(box.open("ann", "TOKEN", sealed)).isEqualTo("s3cret \u00e9");
        assertThatThrownBy(() -> box.open("bob", "TOKEN", sealed)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> box.open("ann", "OTHER", sealed)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new SecretBox("another key for tests that is long enough too").open("ann", "TOKEN", sealed)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void withoutAKeyNothingIsStored() {
        assertThat(new SecretBox("").isReady()).isFalse();
        assertThat(new SecretBox("too short").isReady()).isFalse();
        assertThatThrownBy(() -> new SecretBox("").seal("a", "b", "c")).isInstanceOf(IllegalStateException.class);
    }
}
