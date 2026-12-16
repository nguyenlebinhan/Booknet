package grp3.java.booknet.service.notification;

import grp3.java.booknet.dto.notification.MemberNotificationsView;
import grp3.java.booknet.dto.notification.NotificationPreferenceForm;
import grp3.java.booknet.entity.book_service.Reservation;
import grp3.java.booknet.entity.book_service.BorrowRequest;
import grp3.java.booknet.entity.book_service.Fine;
import grp3.java.booknet.entity.book_service.Loan;
import grp3.java.booknet.entity.notification.NotificationPreference;
import grp3.java.booknet.entity.user.User;

import java.util.List;

public interface NotificationService {

    MemberNotificationsView getMemberNotificationsView(Long userId, String filter);

    long countUnread(Long userId);

    void markAsRead(Long userId, Long notificationId);

    int markAllAsRead(Long userId);

    void updatePreferences(Long userId, NotificationPreferenceForm form);

    NotificationPreference getOrCreatePreference(Long userId);

    void notifyReservationCreated(Reservation reservation);

    void notifyReservationReady(Reservation reservation);

    void notifyReservationExpired(Reservation reservation);

    void notifyReservationCancelled(Reservation reservation, boolean byStaff);

    void notifyReservationFulfilled(Reservation reservation);

    void notifyBorrowRequestApproved(BorrowRequest request, List<String> bookTitles);

    void notifyBorrowRequestRejected(BorrowRequest request, List<String> bookTitles);

    void notifyLoanCheckedOut(Loan loan, List<String> bookTitles);

    void notifyLoanReturned(Loan loan, String bookTitle, String barcode);

    void notifyFineCreated(Fine fine);

    void notifyFinePaid(Fine fine);

    void notifyFineWaived(Fine fine);

    void notifyCardActivated(User member);

    int generateAutomatedLoanReminders();
}
