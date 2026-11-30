package grp3.java.booknet.dto.member;

import grp3.java.booknet.entity.user.RoleDefinition;
import grp3.java.booknet.enums.user.RoleCapability;
import grp3.java.booknet.enums.user.UserRole;

import java.util.List;
import java.util.function.Predicate;

import static grp3.java.booknet.enums.user.RoleCapability.*;

/** Read-only overview of implemented workflows and their role-specific scope. */
public record PermissionComparison(String label, String detail, Predicate<RoleDefinition> canAccess) {

    public String access(RoleDefinition role) {
        return canAccess.test(role) ? "Allowed" : "Not allowed";
    }

    private static boolean is(RoleDefinition role, UserRole... types) {
        for (UserRole type : types) {
            if (role.getSystemRole() == type) return true;
        }
        return false;
    }

    private static boolean has(RoleDefinition role, RoleCapability... capabilities) {
        for (RoleCapability capability : capabilities) {
            if (!role.getCapabilities().contains(capability)) return false;
        }
        return true;
    }

    public static List<PermissionComparison> rows() {
        return List.of(
                new PermissionComparison("Browse the catalog", "Public search and book details.", role -> true),
                new PermissionComparison("Personal account", "Own profile, card and sign-in security; updates depend on permission.",
                        role -> !is(role, UserRole.ROLE_GUEST)),
                new PermissionComparison("Loans and returns", "Member: own loans and permitted requests. Staff: approve loans, renewals and returns.",
                        role -> is(role, UserRole.ROLE_USER) || has(role, CIRCULATION)),
                new PermissionComparison("Reservations", "Member: own holds and permitted requests. Staff: queue and pickups.",
                        role -> is(role, UserRole.ROLE_USER) || has(role, CIRCULATION)),
                new PermissionComparison("Fines and payments", "Member: own fines. Staff: fine records and desk payments.",
                        role -> is(role, UserRole.ROLE_USER)
                                || (is(role, UserRole.ROLE_LIBRARIAN, UserRole.ROLE_ADMIN) && has(role, MEMBER_READ))),
                new PermissionComparison("Catalog management", "Book records, copies, retirement, categories and authors.",
                        role -> is(role, UserRole.ROLE_LIBRARIAN, UserRole.ROLE_ADMIN)
                                && has(role, CATALOG_EDIT, COPY_MANAGE, BOOK_RETIRE)),
                new PermissionComparison("Member service", "Member search, details and card activation.",
                        role -> !is(role, UserRole.ROLE_GUEST, UserRole.ROLE_USER)
                                && has(role, MEMBER_READ, MEMBER_CARD_ACTIVATE)),
                new PermissionComparison("Reports and email", "Staff reports and operational email notifications.",
                        role -> is(role, UserRole.ROLE_LIBRARIAN, UserRole.ROLE_ADMIN)
                                && has(role, MEMBER_READ, SERVICE_EMAIL)),
                new PermissionComparison("User accounts", "Account records, invitations, status and security controls.",
                        role -> is(role, UserRole.ROLE_ADMIN)
                                && has(role, MEMBER_READ, USER_READ, USER_ACCESS_UPDATE)),
                new PermissionComparison("Administration", "Read-only role comparison, library policies and audit log.",
                        role -> is(role, UserRole.ROLE_ADMIN))
        );
    }
}
