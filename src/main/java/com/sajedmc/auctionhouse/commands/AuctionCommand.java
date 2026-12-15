package com.sajedmc.auctionhouse.commands;

import com.sajedmc.auctionhouse.AuctionHouseOptimazed;
import com.sajedmc.auctionhouse.economy.CurrencyDefinition;
import com.sajedmc.auctionhouse.gui.GuiManager;
import com.sajedmc.auctionhouse.migration.MigrationService;
import com.sajedmc.auctionhouse.utils.MessageUtil;
import com.sajedmc.auctionhouse.utils.SoundUtil;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Primary command handler and tab completer for /ah, /auctionhouse, /auction, and configured aliases.
 */
public final class AuctionCommand implements CommandExecutor, TabCompleter {

    private final AuctionHouseOptimazed plugin;
    private final GuiManager gui;

    public AuctionCommand(AuctionHouseOptimazed plugin, GuiManager gui) {
        this.plugin = plugin;
        this.gui = gui;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        return execute(sender, args);
    }

    public boolean execute(CommandSender sender, String[] args) {
        if (args.length == 0) {
            if (!(sender instanceof Player player)) {
                sendHelp(sender);
                return true;
            }
            if (!player.hasPermission("auctionhouse.use")) {
                MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
                return true;
            }
            gui.openMainMenu(player);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "help" -> {
                sendHelp(sender);
                return true;
            }
            case "sell" -> {
                return handleSell(sender, args);
            }
            case "bulksell", "bulk" -> {
                return handleBulkSell(sender, args);
            }
            case "search" -> {
                return handleSearch(sender, args);
            }
            case "listings", "my", "mine" -> {
                Player p = requirePlayer(sender);
                if (p != null) gui.openPlayerListings(p);
                return true;
            }
            case "history" -> {
                Player p = requirePlayer(sender);
                if (p != null) gui.openHistory(p);
                return true;
            }
            case "recover", "claim", "expired" -> {
                Player p = requirePlayer(sender);
                if (p != null) gui.openRecoveryBox(p);
                return true;
            }
            case "admin" -> {
                Player p = requirePlayer(sender);
                if (p != null) gui.openAdmin(p);
                return true;
            }
            case "zmenu" -> {
                Player p = requirePlayer(sender);
                if (p != null) {
                    String menuName = args.length >= 2 ? args[1] : plugin.getConfigManager().getConfig().getString("integrations.zmenu.main-menu-name", "auctionhouse_main");
                    if (!plugin.getZMenuHook().openMenu(p, menuName)) {
                        MessageUtil.sendPrefixed(p, plugin.getConfigManager().getPrefix(), "<red>zMenu is unavailable or menu '" + menuName + "' was not found; opening built-in GUI.</red>", Map.of());
                        gui.openMainMenuInternal(p);
                    }
                }
                return true;
            }
            case "reload" -> {
                if (!sender.hasPermission("auctionhouse.admin.reload")) {
                    MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
                    return true;
                }
                long start = System.currentTimeMillis();
                plugin.reloadPlugin();
                long elapsed = System.currentTimeMillis() - start;
                MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.reloaded"), Map.of("time", String.valueOf(elapsed)));
                return true;
            }
            case "debug" -> {
                if (!sender.hasPermission("auctionhouse.debug")) {
                    MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
                    return true;
                }
                boolean next = !plugin.getConfigManager().isDebugEnabled();
                plugin.getConfigManager().setDebugEnabled(next);
                MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("admin.debug-toggled"), Map.of("state", String.valueOf(next)));
                return true;
            }
            case "migrate" -> {
                return handleMigrate(sender, args);
            }
            case "testdata" -> {
                return handleTestData(sender, args);
            }
            case "update" -> {
                return handleUpdate(sender, args);
            }
            default -> {
                sendHelp(sender);
                return true;
            }
        }
    }

    private boolean handleSell(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null) return true;
        if (!player.hasPermission("auctionhouse.sell")) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("sell.no-item"), Map.of());
            SoundUtil.play(player, plugin.getConfigManager(), "fail");
            return true;
        }
        if (args.length < 2) {
            String defCurr = plugin.getEconomyRegistry().getDefaultCurrency().map(CurrencyDefinition::getId).orElse("money");
            double min = plugin.getPriceLimits().getEffectiveMin(hand.getType(), plugin.getEconomyRegistry().getDefaultCurrency().orElse(null));
            gui.openQuantitySelect(player, hand.clone(), min, defCurr);
            return true;
        }

        double price;
        try {
            price = Double.parseDouble(args[1]);
        } catch (NumberFormatException ex) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.invalid-number"), Map.of("input", args[1]));
            return true;
        }

        int amount = hand.getAmount();
        if (args.length >= 3) {
            try {
                amount = Integer.parseInt(args[2]);
            } catch (NumberFormatException ex) {
                MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.invalid-number"), Map.of("input", args[2]));
                return true;
            }
        }
        if (amount != hand.getAmount() && !plugin.getConfigManager().getConfig().getBoolean("listing.allow-partial-stack-sell", true)) {
            amount = hand.getAmount();
        }

        String currencyId = args.length >= 4
                ? args[3].toLowerCase(Locale.ROOT)
                : plugin.getEconomyRegistry().getDefaultCurrency().map(CurrencyDefinition::getId).orElse("money");

        if (plugin.getConfigManager().getConfig().getBoolean("listing.require-sell-confirmation", true)) {
            gui.openConfirmSell(player, hand.clone(), amount, price, currencyId);
        } else {
            final int finalAmount = amount;
            plugin.getTransactionManager().createListing(player, hand.clone(), finalAmount, price, currencyId)
                    .thenAccept(res -> plugin.getScheduler().runForEntity(player, () -> {
                        if (res.success()) {
                            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("sell.listed-success"), Map.of(
                                    "amount", String.valueOf(finalAmount),
                                    "item", res.listing().getItemDisplayName(),
                                    "price", plugin.getEconomyRegistry().format(currencyId, price),
                                    "tax", plugin.getEconomyRegistry().format(currencyId, res.sellerTax()),
                                    "net", plugin.getEconomyRegistry().format(currencyId, res.netPayout())
                            ));
                            SoundUtil.play(player, plugin.getConfigManager(), "sell-item");
                        } else {
                            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage(res.messageKey()), res.placeholders());
                            SoundUtil.play(player, plugin.getConfigManager(), "fail");
                        }
                    }));
        }
        return true;
    }

    private boolean handleBulkSell(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null) return true;
        if (!player.hasPermission("auctionhouse.sell")) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        ItemStack hand = player.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("sell.no-item"), Map.of());
            return true;
        }
        if (args.length < 2) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), "<yellow>Usage: /ah bulksell <unitPrice> [currency]</yellow>", Map.of());
            return true;
        }
        double unitPrice;
        try {
            unitPrice = Double.parseDouble(args[1]);
        } catch (NumberFormatException ex) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.invalid-number"), Map.of("input", args[1]));
            return true;
        }
        String currencyId = args.length >= 3
                ? args[2].toLowerCase(Locale.ROOT)
                : plugin.getEconomyRegistry().getDefaultCurrency().map(CurrencyDefinition::getId).orElse("money");
        gui.openBulkSell(player, hand.clone(), unitPrice, currencyId);
        return true;
    }

    private boolean handleSearch(CommandSender sender, String[] args) {
        Player player = requirePlayer(sender);
        if (player == null) return true;
        if (!player.hasPermission("auctionhouse.search")) {
            MessageUtil.sendPrefixed(player, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        if (args.length < 2) {
            gui.openSearch(player);
            return true;
        }
        String query = String.join(" ", java.util.Arrays.copyOfRange(args, 1, args.length));
        gui.getSession(player.getUniqueId()).setSearchQuery(query);
        gui.openMainMenu(player);
        return true;
    }

    private boolean handleMigrate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("auctionhouse.admin")) {
            MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        if (args.length < 2) {
            MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), "<yellow>Usage: /ah migrate <filename.json|filename.yml> [--dry-run]</yellow>", Map.of());
            return true;
        }
        String file = args[1];
        boolean dryRun = args.length >= 3 && args[2].equalsIgnoreCase("--dry-run");
        plugin.getScheduler().runAsync(() -> {
            MigrationService.MigrationReport report = plugin.getMigrationService().migrateFromFile(file, dryRun);
            plugin.getScheduler().runGlobal(() -> {
                MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(),
                        "<gold>Migration Report (" + (report.dryRun() ? "DRY RUN" : "COMMITTED") + "):</gold> "
                                + "<white>Format=" + report.detectedFormat()
                                + ", Players=" + report.playersDetected()
                                + ", Listings=" + report.listingsImported()
                                + ", History=" + report.historyImported()
                                + ", Failed=" + report.failedCount() + "</white>",
                        Map.of());
                for (String err : report.errors()) {
                    MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), "<red> - " + err + "</red>", Map.of());
                }
            });
        });
        return true;
    }

    private boolean handleTestData(CommandSender sender, String[] args) {
        if (!sender.hasPermission("auctionhouse.admin")) {
            MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        if (!plugin.getTestDataGenerator().isEnabled()) {
            MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("admin.testdata-disabled"), Map.of());
            return true;
        }
        int count = 20;
        if (args.length >= 2) {
            try {
                count = Integer.parseInt(args[1]);
            } catch (NumberFormatException ex) {
                MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.invalid-number"), Map.of("input", args[1]));
                return true;
            }
        }
        final int targetCount = count;
        plugin.getScheduler().runAsync(() -> {
            int created = plugin.getTestDataGenerator().generate(targetCount);
            plugin.getScheduler().runGlobal(() -> MessageUtil.sendPrefixed(
                    sender,
                    plugin.getConfigManager().getPrefix(),
                    plugin.getConfigManager().getMessage("admin.testdata-created"),
                    Map.of("count", String.valueOf(created))
            ));
        });
        return true;
    }

    private boolean handleUpdate(CommandSender sender, String[] args) {
        if (!sender.hasPermission("auctionhouse.admin.update")) {
            MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.no-permission"), Map.of());
            return true;
        }
        String action = args.length >= 2 ? args[1].toLowerCase(Locale.ROOT) : "check";
        switch (action) {
            case "check" -> plugin.getUpdateService().check(sender, false);
            case "install", "download" -> plugin.getUpdateService().check(sender, true);
            default -> MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(),
                    "<yellow>Usage: /ah update <check|install></yellow>", Map.of());
        }
        return true;
    }

    private Player requirePlayer(CommandSender sender) {
        if (sender instanceof Player player) {
            return player;
        }
        MessageUtil.sendPrefixed(sender, plugin.getConfigManager().getPrefix(), plugin.getConfigManager().getMessage("general.player-only"), Map.of());
        return null;
    }

    private void sendHelp(CommandSender sender) {
        MessageUtil.sendPrefixed(sender, "", plugin.getConfigManager().getMessage("commands.help-header"), Map.of());
        for (String line : plugin.getConfigManager().getMessagesConfig().getStringList("commands.help-lines")) {
            sender.sendMessage(MessageUtil.parse(line));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        if (args.length == 1) {
            List<String> subs = new ArrayList<>(List.of("help", "sell", "bulksell", "search", "listings", "history", "recover"));
            if (sender.hasPermission("auctionhouse.admin")) {
                subs.addAll(List.of("admin", "reload", "migrate", "testdata"));
            }
            if (sender.hasPermission("auctionhouse.admin.update")) {
                subs.add("update");
            }
            if (sender.hasPermission("auctionhouse.debug")) {
                subs.add("debug");
            }
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return subs.stream().filter(s -> s.startsWith(prefix)).toList();
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("update") && sender.hasPermission("auctionhouse.admin.update")) {
            return List.of("check", "install").stream()
                    .filter(option -> option.startsWith(args[1].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        if (args.length == 4 && args[0].equalsIgnoreCase("sell")) {
            return plugin.getEconomyRegistry().getAvailableCurrencies().stream()
                    .map(CurrencyDefinition::getId)
                    .toList();
        }
        if (args.length == 3 && (args[0].equalsIgnoreCase("bulksell") || args[0].equalsIgnoreCase("bulk"))) {
            return plugin.getEconomyRegistry().getAvailableCurrencies().stream()
                    .map(CurrencyDefinition::getId)
                    .toList();
        }
        return List.of();
    }
}
