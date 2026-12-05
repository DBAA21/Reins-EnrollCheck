package org.enrollcheck.core.notify;

/**
 * DR-10: the only way system email leaves EnrollCheck. v1 is {@link OutboxNotifier}, which stores the notice in the
 * organization's outbox and never sends; a mail-service adapter can replace it later. No SMTP or email SDK is used
 * outside an implementation of this interface. Calls may block; callers make them off actor threads.
 */
public interface Notifier {

  /** Records or sends the notice. A notice whose key was already handled is ignored. */
  void send(Notice notice);
}
