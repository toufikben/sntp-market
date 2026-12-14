package dz.sntp.market.ui

/**
 * Where an advertiser goes to arrange an ad manually. Two constants because
 * the buyer chooses the channel, and both are conversation targets, never a
 * payment link: the app is a broker, the money changes hands outside it, and
 * the owner activates the campaign only after payment arrives.
 *
 * A blank value hides its button: a WhatsApp button pointing nowhere is
 * worse than no button, because it looks like the offer is broken.
 *
 * The numbers are the owner's own trading contacts (the same pair the Herafi
 * app publishes), kept in ONE file so changing channels is a one-line edit.
 */
object AdvertiseContacts {
    /** Digits only, with country code, e.g. "213555123456". */
    const val WHATSAPP_NUMBER: String = "213541558675"

    /** Operator mailbox for advertisers who cannot pay through Google Play. */
    const val EMAIL: String = "www.toufik.bendjeddah@gmail.com"
}
