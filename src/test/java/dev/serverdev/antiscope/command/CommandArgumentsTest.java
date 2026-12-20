package dev.serverdev.antiscope.command;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CommandArgumentsTest {

    @Test
    void subcommandsMatchDocumentation() {
        assertEquals(List.of("status", "stats", "check", "scan", "profile", "whitelist", "blacklist",
                "reload"), AntiScopeCommand.subcommands());
    }

    @Test
    void tabCompleteFiltersByPrefix() {
        assertEquals(List.of("status", "stats"), AntiScopeCommand.filterPrefix(
                AntiScopeCommand.subcommands(), "st"));
        assertEquals(List.of("scan"), AntiScopeCommand.filterPrefix(AntiScopeCommand.subcommands(), "SC"));
        assertTrue(AntiScopeCommand.filterPrefix(AntiScopeCommand.subcommands(), "zzz").isEmpty());
        assertEquals(AntiScopeCommand.subcommands(), AntiScopeCommand.filterPrefix(
                AntiScopeCommand.subcommands(), ""));
    }
}