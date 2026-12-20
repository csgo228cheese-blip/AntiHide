package dev.serverdev.antiscope.stats;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Accounts connected through a shared device id or IP address. Membership is
 * the connected component of the account-device-account / account-ip-account
 * graph, so a chain can bridge several devices over time.
 */
public record AccountChain(
        UUID root,
        String rootName,
        UUID primaryOwner,
        String primaryOwnerName,
        List<Member> members,
        Set<String> devices,
        Set<String> ips) {

    public record Member(
            PlayerProfile profile,
            Set<String> sharedDevices,
            Set<String> sharedIps) {
    }

    public boolean found() {
        return !members.isEmpty();
    }
}