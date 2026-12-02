package dev.itemeditgui.test;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.itemeditgui.text.Fmt;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemLore;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Stand-in for the server plugins (ItemEdit and /custommodel) so the tour can run in singleplayer. */
public class FakeItemEdit implements ModInitializer {
	public static int commands;

	@Override
	public void onInitialize() {
		CommandRegistrationCallback.EVENT.register((d, ctx, sel) -> {
			d.register(Commands.literal("ie")
				.then(Commands.literal("help").executes(c -> ok(c, "ItemEdit help")))
				.then(Commands.literal("rename").then(Commands.argument("t", StringArgumentType.greedyString()).executes(c -> hand(c, s -> {
					String t = StringArgumentType.getString(c, "t");
					if (t.equals("-clear")) s.remove(DataComponents.CUSTOM_NAME);
					else if (!t.startsWith("-")) s.set(DataComponents.CUSTOM_NAME, Fmt.parse(t, 0xFFFFFF));
				}))))
				.then(Commands.literal("lore")
					.then(Commands.literal("add").then(Commands.argument("t", StringArgumentType.greedyString()).executes(c -> lore(c, l -> l.add(Fmt.parse(StringArgumentType.getString(c, "t")))))))
					.then(Commands.literal("set").then(Commands.argument("n", IntegerArgumentType.integer(1)).then(Commands.argument("t", StringArgumentType.greedyString()).executes(c -> lore(c, l -> {
						int n = IntegerArgumentType.getInteger(c, "n") - 1;
						while (l.size() <= n) l.add(Component.empty());
						l.set(n, Fmt.parse(StringArgumentType.getString(c, "t")));
					})))))
					.then(Commands.literal("remove").then(Commands.argument("n", IntegerArgumentType.integer(1)).executes(c -> lore(c, l -> {
						int n = IntegerArgumentType.getInteger(c, "n") - 1;
						if (n < l.size()) l.remove(n);
					}))))
					.then(Commands.literal("reset").executes(c -> lore(c, List::clear)))));
			d.register(Commands.literal("custommodel")
				.executes(c -> hand(c, s -> s.remove(DataComponents.CUSTOM_MODEL_DATA)))
				.then(Commands.argument("m", StringArgumentType.greedyString()).executes(c -> hand(c, s ->
					s.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(StringArgumentType.getString(c, "m")), List.of()))))));
			d.register(Commands.literal("model").then(Commands.literal("clear")
				.executes(c -> hand(c, s -> s.remove(DataComponents.CUSTOM_MODEL_DATA)))));
		});
	}

	private static int ok(CommandContext<CommandSourceStack> c, String msg) {
		c.getSource().sendSuccess(() -> Component.literal(msg), false);
		return 1;
	}

	private static int hand(CommandContext<CommandSourceStack> c, Consumer<ItemStack> f) throws CommandSyntaxException {
		ItemStack s = c.getSource().getPlayerOrException().getMainHandItem();
		if (s.isEmpty()) {
			c.getSource().sendFailure(Component.literal("Возьмите предмет в руку"));
			return 0;
		}
		f.accept(s);
		commands++;
		return 1;
	}

	private static int lore(CommandContext<CommandSourceStack> c, Consumer<List<Component>> f) throws CommandSyntaxException {
		return hand(c, s -> {
			ItemLore cur = s.get(DataComponents.LORE);
			List<Component> l = new ArrayList<>(cur == null ? List.of() : cur.lines());
			f.accept(l);
			if (l.isEmpty()) s.remove(DataComponents.LORE);
			else s.set(DataComponents.LORE, new ItemLore(l));
		});
	}
}
