package com.Orka.util;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MailPageTest {
    @Test
    void whatPeopleTypeStaysText() {
        String evil = "<img src=x onerror=alert(1)>\"'&";
        String html = MailPage.html(evil, List.of(evil), evil, evil, "https://orka.test/\"onclick=\"x", evil);
        assertThat(html).doesNotContain("<img").doesNotContain("\"onclick").contains("&lt;img src=x onerror=alert(1)&gt;&quot;&#39;&amp;");
    }
}
