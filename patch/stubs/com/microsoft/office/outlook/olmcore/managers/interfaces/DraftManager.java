package com.microsoft.office.outlook.olmcore.managers.interfaces;
/** Compile-time stub only; the real class is in the APK. */
import com.microsoft.office.outlook.olmcore.enums.RecipientType;
import com.microsoft.office.outlook.olmcore.model.interfaces.*;
public interface DraftManager {
    DraftMessage getDraftMessage(ThreadId threadId, MessageId messageId) throws Exception;
    boolean removeRecipientFromDraft(MessageId messageId, Recipient recipient, RecipientType type);
}
