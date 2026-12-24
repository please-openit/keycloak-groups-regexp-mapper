package it.pleaseopen.protocolmapper.groupfilterregexp;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.text.MessageFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.ServiceLoader;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.keycloak.models.GroupModel;
import org.keycloak.models.ProtocolMapperModel;
import org.keycloak.models.UserModel;
import org.keycloak.models.UserSessionModel;
import org.keycloak.protocol.ProtocolMapper;
import org.keycloak.protocol.ProtocolMapperConfigException;
import org.keycloak.protocol.oidc.OIDCLoginProtocol;
import org.keycloak.provider.ProviderConfigProperty;
import org.keycloak.representations.AccessToken;

/** The user belongs to /staff, /staff/app-admin, /app-reader and /App-Editor. */
class GroupFilterRegexpMembershipMapperTest {

    private final GroupFilterRegexpMembershipMapper mapper = new GroupFilterRegexpMembershipMapper();

    @ParameterizedTest(name = "{0}, full path {1}: {2}")
    @CsvSource({
            // The expression is searched anywhere in the name, unless it is anchored.
            "app, false, app-admin app-reader",
            "^app-, false, app-admin app-reader",
            "admin$, false, app-admin",
            "^(staff|app-reader)$, false, staff app-reader",
            "(?i)^app-, false, app-admin app-reader App-Editor",
            ".*, false, staff app-admin app-reader App-Editor",
            // With the full path, it applies to the path.
            "^/staff, true, /staff /staff/app-admin",
            "^/staff/, true, /staff/app-admin",
            "app-, true, /staff/app-admin /app-reader",
    })
    void keepsTheMatchingGroups(String regexp, boolean fullPath, String expected) {
        assertEquals(List.of(expected.split(" ")), claim(regexp, fullPath));
    }

    @ParameterizedTest
    @CsvSource({"^nothing$, false", "^staff, true"})
    void addsNoClaimWithoutAMatch(String regexp, boolean fullPath) {
        Object claim = claim(regexp, fullPath);
        assertTrue(claim == null || List.of().equals(claim), () -> "Unexpected claim: " + claim);
    }

    /** The login must go on, without exposing the groups that could not be filtered. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "(", "[a-", "*"})
    void addsNoClaimWithoutAValidExpression(String regexp) {
        assertNull(claim(regexp, false));
        assertNull(claim(regexp, true));
    }

    /** Keycloak 26.8.2 formats the message this way: without key, or with a brace, it fails with an HTTP 500 error. */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "(", "[a-", "*", "a{", "\\p{foo}"})
    void refusesToSaveAnInvalidExpression(String regexp) {
        ProtocolMapperConfigException error = assertThrows(ProtocolMapperConfigException.class,
                () -> mapper.validateConfig(null, null, null, model(regexp, false)));
        String message = new Properties().getProperty(error.getMessageKey(), error.getMessage());
        assertEquals("The regexp is missing or invalid", MessageFormat.format(message, error.getParameters()));
    }

    @ParameterizedTest
    @ValueSource(strings = {".*", "^app-", "^/staff/", "^(staff|app-reader)$"})
    void savesAValidExpression(String regexp) {
        assertDoesNotThrow(() -> mapper.validateConfig(null, null, null, model(regexp, false)));
    }

    /** One matching group must still give a list. */
    @Test
    void alwaysGivesAList() {
        assertEquals(List.of("staff"), claim("^staff$", false));
    }

    @Test
    void createsAModel() {
        ProtocolMapperModel model =
                GroupFilterRegexpMembershipMapper.create("groups", "groups", false, null, true, false, true);
        assertEquals("oidc-group-membership-regexp-mapper", model.getProtocolMapper());
        assertEquals(OIDCLoginProtocol.LOGIN_PROTOCOL, model.getProtocol());
        assertEquals(Map.of("claim.name", "groups", "access.token.claim", "true", "introspection.token.claim", "true"),
                model.getConfig());
    }

    @Test
    void declaresItsConfiguration() {
        List<String> names = mapper.getConfigProperties().stream()
                .map(ProviderConfigProperty::getName).collect(Collectors.toList());
        assertTrue(names.containsAll(List.of("claim.name", "full.path", "regexp", "access.token.claim", "id.token.claim")),
                names::toString);
    }

    @Test
    void isRegistered() {
        assertEquals("oidc-group-membership-regexp-mapper", mapper.getId());
        assertTrue(ServiceLoader.load(ProtocolMapper.class).stream()
                .anyMatch(provider -> provider.type().equals(GroupFilterRegexpMembershipMapper.class)));
    }

    /**
     * Reflection is used because the compiler does not catch an API change when Maven reuses
     * classes compiled against another Keycloak version.
     */
    @Test
    void implementsEveryAbstractMethod() {
        for (Method method : GroupFilterRegexpMembershipMapper.class.getMethods()) {
            assertFalse(Modifier.isAbstract(method.getModifiers()), () -> "Not implemented: " + method);
        }
    }

    private Object claim(String regexp, boolean fullPath) {
        GroupModel staff = group("staff", null);
        Stream<GroupModel> groups =
                Stream.of(staff, group("app-admin", staff), group("app-reader", null), group("App-Editor", null));
        UserModel user = mock(UserModel.class);
        when(user.getGroupsStream()).thenReturn(groups);
        UserSessionModel userSession = mock(UserSessionModel.class);
        when(userSession.getUser()).thenReturn(user);

        AccessToken token = new AccessToken();
        mapper.setClaim(token, model(regexp, fullPath), userSession);
        return token.getOtherClaims().get("groups");
    }

    private static ProtocolMapperModel model(String regexp, boolean fullPath) {
        ProtocolMapperModel model =
                GroupFilterRegexpMembershipMapper.create("groups", "groups", false, null, true, true, true);
        if (regexp != null) {
            model.getConfig().put("regexp", regexp);
        }
        model.getConfig().put("full.path", String.valueOf(fullPath));
        return model;
    }

    private static GroupModel group(String name, GroupModel parent) {
        GroupModel group = mock(GroupModel.class);
        when(group.getName()).thenReturn(name);
        when(group.getParent()).thenReturn(parent);
        return group;
    }
}
