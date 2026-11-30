package grp3.java.booknet;

import grp3.java.booknet.dto.member.PermissionComparison;
import grp3.java.booknet.entity.user.RoleDefinition;
import grp3.java.booknet.enums.user.RoleCapability;
import grp3.java.booknet.enums.user.UserRole;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static grp3.java.booknet.enums.user.RoleCapability.*;
import static org.assertj.core.api.Assertions.assertThat;

class PermissionComparisonTests {
    private RoleDefinition role(UserRole type, RoleCapability... capabilities) {
        var role = new RoleDefinition();
        role.setSystemRole(type);
        role.setCapabilities(new HashSet<>(Set.of(capabilities)));
        return role;
    }

    private String access(String label, RoleDefinition role) {
        return PermissionComparison.rows().stream().filter(row -> row.label().equals(label))
                .findFirst().orElseThrow().access(role);
    }

    @Test
    void administratorDefaultsAllowEveryComparisonGroup() {
        var admin = role(UserRole.ROLE_ADMIN, UserRole.defaults(UserRole.ROLE_ADMIN).toArray(RoleCapability[]::new));
        assertThat(PermissionComparison.rows()).hasSize(10)
                .allSatisfy(group -> assertThat(group.access(admin)).isEqualTo("Allowed"));
    }

    @Test
    void guestAndMemberDoNotGainStaffAccess() {
        var guest = role(UserRole.ROLE_GUEST);
        var member = role(UserRole.ROLE_USER, UserRole.defaults(UserRole.ROLE_USER).toArray(RoleCapability[]::new));
        assertThat(access("Browse the catalog", guest)).isEqualTo("Allowed");
        assertThat(access("Personal account", guest)).isEqualTo("Not allowed");
        assertThat(access("Personal account", member)).isEqualTo("Allowed");
        assertThat(access("Loans and returns", member)).isEqualTo("Allowed");
        assertThat(access("Reservations", member)).isEqualTo("Allowed");
        assertThat(access("Fines and payments", member)).isEqualTo("Allowed");
        assertThat(access("Catalog management", member)).isEqualTo("Not allowed");
        assertThat(access("User accounts", member)).isEqualTo("Not allowed");
    }

    @Test
    void staffAndAdministrationAreasFollowRoleAndCapabilityGuards() {
        var librarian = role(UserRole.ROLE_LIBRARIAN, UserRole.defaults(UserRole.ROLE_LIBRARIAN).toArray(RoleCapability[]::new));
        assertThat(access("Loans and returns", librarian)).isEqualTo("Allowed");
        assertThat(access("Reservations", librarian)).isEqualTo("Allowed");
        assertThat(access("Member service", librarian)).isEqualTo("Allowed");
        assertThat(access("Reports and email", librarian)).isEqualTo("Allowed");
        assertThat(access("User accounts", librarian)).isEqualTo("Not allowed");
        assertThat(access("Catalog management", role(UserRole.ROLE_LIBRARIAN, CATALOG_EDIT))).isEqualTo("Not allowed");
        assertThat(access("Catalog management", role(UserRole.ROLE_LIBRARIAN, CATALOG_EDIT, COPY_MANAGE, BOOK_RETIRE))).isEqualTo("Allowed");
        assertThat(access("Member service", role(null, MEMBER_READ))).isEqualTo("Not allowed");
        assertThat(access("Member service", role(null, MEMBER_READ, MEMBER_CARD_ACTIVATE))).isEqualTo("Allowed");
        assertThat(access("User accounts", role(UserRole.ROLE_ADMIN, USER_READ))).isEqualTo("Not allowed");
    }
}
