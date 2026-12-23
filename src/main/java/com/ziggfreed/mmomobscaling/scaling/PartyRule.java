package com.ziggfreed.mmomobscaling.scaling;

/**
 * How a roaming boss grows with the players fighting it: each player past the first who has hurt it adds
 * {@link #bossPerPlayer} of its health, counting no more than {@link #bossMostPlayers} players. No other monster has a
 * party rule, and nothing about a player is read but that he hurt the boss.
 *
 * <p>Pure and immutable: the settings fold builds one ({@code MobScalingConfig.overlayParty}, per leaf, a world file's
 * last), and the boss's own count asks it ({@code ScaledMobComponent.countPlayer}). {@link #NONE} is the switched-off
 * rule.
 *
 * @param enabled         whether a roaming boss counts players at all in this world
 * @param bossPerPlayer   the share of its health each counted player past the first adds, inside
 *                        {@link StrengthRange#BOSS_PER_PLAYER}
 * @param bossMostPlayers the most players it counts, at least 1
 */
public record PartyRule(boolean enabled, double bossPerPlayer, int bossMostPlayers) {

    /** The rule that counts no one. */
    public static final PartyRule NONE = new PartyRule(false, 0.0, 1);

    public PartyRule {
        bossPerPlayer = StrengthRange.BOSS_PER_PLAYER.hold(bossPerPlayer, 0.0);
        bossMostPlayers = Math.max(1, bossMostPlayers);
    }

    /**
     * What a boss {@code players} have hurt multiplies its health by: {@code 1 + bossPerPlayer x (players - 1)}, the
     * players held to {@link #bossMostPlayers}; 1 for one player or none, and where the rule is off.
     */
    public double healthShare(int players) {
        if (!enabled || players < 2) {
            return 1.0;
        }
        return 1.0 + bossPerPlayer * (Math.min(players, bossMostPlayers) - 1);
    }
}
