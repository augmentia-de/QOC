package de.augmentia.qoc.team.app;

import de.augmentia.qoc.team.adapter.TeamPackSourceFactory;
import de.augmentia.qoc.team.domain.TeamPack;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClasspathPackTest {

    @Test
    void shippedCodingTeamPackIsValid() {
        var source = TeamPackSourceFactory.classpath();
        TeamPack pack = source.find("coding-team").orElseThrow();
        assertThat(pack.id()).isEqualTo("coding-team");
        assertThat(pack.agents()).hasSize(3);
        assertThat(pack.agents().stream().filter(TeamPack.PackAgent::lead)).hasSize(1);
        assertThat(new TeamPackValidator(java.util.Set.of("auto")).validate(pack).ok()).isTrue();
    }

    @Test
    void pathTraversalIsRejected() {
        assertThat(TeamPackSourceFactory.classpath().find("../secret")).isEmpty();
        assertThat(TeamPackSourceFactory.create("file:/tmp/../etc").find("../x")).isEmpty();
    }
}
