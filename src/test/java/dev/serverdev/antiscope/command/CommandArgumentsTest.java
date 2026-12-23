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

    @Test
    void tabCompleteMatchesPlayerNamesCaseInsensitively() {
        List<String> names = List.of("Crithel", "p0zet1v4ik", "MR_DEDOKI");
        assertEquals(List.of("Crithel"), AntiScopeCommand.filterPrefix(names, "cr"));
        assertEquals(List.of("Crithel"), AntiScopeCommand.filterPrefix(names, "C"));
        assertEquals(List.of("p0zet1v4ik"), AntiScopeCommand.filterPrefix(names, "P"));
        assertEquals(List.of("MR_DEDOKI"), AntiScopeCommand.filterPrefix(names, "mr_"));
        assertEquals(names, AntiScopeCommand.filterPrefix(names, ""));
        assertTrue(AntiScopeCommand.filterPrefix(names, "x").isEmpty());
    }
}
