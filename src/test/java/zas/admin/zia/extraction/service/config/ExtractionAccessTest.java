package zas.admin.zia.extraction.service.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ExtractionAccessTest {

    private static final String EXTRACTION =
            "cn=EXTRACTION,ou=DEV,ou=MyApp,ou=Applications,ou=Groups,dc=example,dc=org";
    private static final String ADMIN =
            "cn=ADMIN,ou=DEV,ou=MyApp,ou=Applications,ou=Groups,dc=example,dc=org";

    private final ExtractionAccess access = new ExtractionAccess(EXTRACTION + " ; " + ADMIN + ";");

    @Test
    void grantsCallerHoldingAnyConfiguredGroup() {
        assertThat(access.isGranted(authenticated("ROLE_USER", EXTRACTION))).isTrue();
        assertThat(access.isGranted(authenticated(ADMIN))).isTrue();
    }

    @Test
    void comparesDnsCaseAndWhitespaceInsensitively() {
        String variant = "CN=extraction, OU=dev, ou=MyApp, ou=Applications, ou=Groups, dc=EXAMPLE, dc=org";

        assertThat(access.isGranted(authenticated(variant))).isTrue();
    }

    @Test
    void deniesSameCnInAnotherBranch() {
        assertThat(access.isGranted(authenticated(EXTRACTION.replace("ou=DEV", "ou=TEST")))).isFalse();
        assertThat(access.isGranted(authenticated("cn=EXTRACTION"))).isFalse();
    }

    @Test
    void ignoresNonDnAuthorities() {
        assertThat(access.isGranted(authenticated("ROLE_EXTRACTION", "EXTRACTION", "not a dn"))).isFalse();
    }

    @Test
    void deniesMissingOrAnonymousOrUnauthenticatedCaller() {
        Authentication unauthenticated = new TestingAuthenticationToken("jdoe", "n/a", AuthorityUtils.createAuthorityList(EXTRACTION));
        unauthenticated.setAuthenticated(false);

        assertThat(access.isGranted(null)).isFalse();
        assertThat(access.isGranted(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")))).isFalse();
        assertThat(access.isGranted(unauthenticated)).isFalse();
    }

    @Test
    void emptyConfigurationDeniesEveryone() {
        assertThat(new ExtractionAccess("").isGranted(authenticated(EXTRACTION))).isFalse();
        assertThat(new ExtractionAccess(" ; ").isGranted(authenticated(EXTRACTION))).isFalse();
        assertThat(new ExtractionAccess(null).isGranted(authenticated(EXTRACTION))).isFalse();
    }

    @Test
    void invalidConfiguredDnFailsFast() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ExtractionAccess(EXTRACTION + ";EXTRACTION"))
                .withMessageContaining("EXTRACTION");
    }

    private static Authentication authenticated(String... authorities) {
        return new TestingAuthenticationToken("jdoe", "n/a", authorities);
    }
}
