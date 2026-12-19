package dev.serverdev.antihide.command;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandArgumentsTest {

    @Test
    void subcommandsMatchDocumentation() {
        assertEquals(List.of("status", "stats", "check", "scan", "profile", "whitelist", "blacklist",
                "ban", "unban", "device", "reload"), AntiHideCommand.subcommands());
    }

    @Test
    void tabCompleteFiltersByPrefix() {
        assertEquals(List.of("status", "stats"), AntiHideCommand.filterPrefix(
                AntiHideCommand.subcommands(), "st"));
        assertEquals(List.of("scan"), AntiHideCommand.filterPrefix(AntiHideCommand.subcommands(), "SC"));
        assertTrue(AntiHideCommand.filterPrefix(AntiHideCommand.subcommands(), "zzz").isEmpty());
        assertEquals(AntiHideCommand.subcommands(), AntiHideCommand.filterPrefix(
                AntiHideCommand.subcommands(), ""));
    }
}