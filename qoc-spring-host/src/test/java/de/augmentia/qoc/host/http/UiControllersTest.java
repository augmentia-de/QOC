package de.augmentia.qoc.host.http;

import de.augmentia.qoc.host.config.QocProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UiControllersTest {

    @Test
    void externalUiServesFilesAndFallsBackToIndex(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("index.html"), "<html>ui</html>");
        Files.writeString(root.resolve("app.js"), "console.log('ui')");
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new ExternalUiController(properties(root))).build();

        mvc.perform(get("/app/app.js"))
                .andExpect(status().isOk())
                .andExpect(content().string("console.log('ui')"));
        mvc.perform(get("/app/some/deep/link"))
                .andExpect(status().isOk())
                .andExpect(content().string("<html>ui</html>"));
    }

    @Test
    void externalUiIsNotFoundWithoutARoot() throws Exception {
        MockMvc mvc = MockMvcBuilders.standaloneSetup(
                new ExternalUiController(properties(null))).build();
        mvc.perform(get("/app/app.js")).andExpect(status().isNotFound());
    }

    @Test
    void uiConfigExposesFeatureFlags() {
        QocProperties properties = new QocProperties(null, null, null, null,
                new QocProperties.Workflows(true, false),
                new QocProperties.Team(true, true));
        String config = new UiConfigController(properties, "build").config();

        assertThat(config).startsWith("window.QOC_AUTH = {")
                .contains("\"workflowsEnabled\":true")
                .contains("\"generateEnabled\":false")
                .contains("\"teamsEnabled\":true")
                .contains("\"defaultAgent\":\"build\"");
    }

    private static QocProperties properties(Path uiDir) {
        return new QocProperties(null, null, null, new QocProperties.Ui(uiDir), null, null);
    }
}
