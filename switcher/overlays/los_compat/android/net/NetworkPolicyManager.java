package android.net;

/**
 * Compile-only holder so javac emits android/net/NetworkPolicyManager$AllowedTransportsCallback.class.
 * Only the inner interface class is packaged into OneOSLosCompat.jar so the guest's own
 * NetworkPolicyManager class is never shadowed.
 */
public class NetworkPolicyManager {
    public interface AllowedTransportsCallback {
        default void onUidsAllowedTransportsChanged(int[] uids, long[] allowedTransports) {}
    }
}
