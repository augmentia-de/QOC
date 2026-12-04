package de.augmentia.oc.engine.core.port.world;

import java.util.List;

/**
 * Email client port: fetch, read and send emails via IMAP/SMTP. Implementations
 * live in the adapter layer (e.g. Jakarta Mail).
 */
public interface EmailClient {

    record FolderInfo(String name, int messageCount, int unreadCount) {}

    record MessageSummary(String uid, String from, String subject, String date,
                          boolean read, boolean flagged, String snippet) {}

    record Attachment(String name, String contentType, long size, String base64Data) {}

    record MessageDetail(String uid, String from, List<String> to, List<String> cc,
                         String subject, String date, String textBody, String htmlBody,
                         List<Attachment> attachments) {}

    record Outgoing(String to, List<String> cc, List<String> bcc, String subject,
                    String body, boolean html, List<String> attachmentPaths) {}

    record MoveRequest(String folder, String uid, String targetFolder,
                       boolean createTargetFolder, boolean keepUnread) {
        public MoveRequest {
            if (folder == null || folder.isBlank()) folder = "INBOX";
            if (uid == null) uid = "";
            if (targetFolder == null) targetFolder = "";
        }
    }

    record MoveResult(String uid, String targetFolder, boolean moved, String error) {
        public MoveResult {
            if (uid == null) uid = "";
            if (targetFolder == null) targetFolder = "";
            if (error == null) error = "";
        }

        public static MoveResult ok(String uid, String targetFolder) {
            return new MoveResult(uid, targetFolder, true, "");
        }

        public static MoveResult failed(String uid, String targetFolder, String error) {
            return new MoveResult(uid, targetFolder, false, error);
        }
    }

    List<FolderInfo> listFolders();

    List<MessageSummary> listMessages(String folder, int limit, int offset, boolean unreadOnly, String search);

    MessageDetail readMessage(String folder, String uid);

    /**
     * Reads a message. Implementations that can change flags should only mark
     * the message as read when {@code markRead} is true.
     */
    default MessageDetail readMessage(String folder, String uid, boolean markRead) {
        return readMessage(folder, uid);
    }

    /** Moves messages, returning one result per request. */
    List<MoveResult> moveMessages(List<MoveRequest> requests);

    void send(Outgoing message);

    /** Close underlying connections. */
    void close();
}