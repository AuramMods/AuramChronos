package art.arcane.auramchronos.smoke;

import art.arcane.auramchronos.Thermal;
import cofh.core.common.fluid.PotionFluid;
import cofh.lib.api.control.IRedstoneControllable.ControlMode;
import cofh.lib.common.fluid.ManagedTankInv;
import cofh.lib.common.inventory.ManagedItemInv;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.fluids.FluidStack;
import net.minecraftforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class EngineThermalMatrix {
    private record Case(Thermal.Station machine, EngineWitness.Counts counts) {
        ManagedItemInv items() { return (ManagedItemInv) machine.getItemInv(); }
        ManagedTankInv tanks() { return (ManagedTankInv) machine.getTankInv(); }

        void feed(Item item, int count) { items().getInputSlots().get(0).setItemStack(new ItemStack(item, count)); }
        void fill(FluidStack fluid) {
            var tank = tanks().getInputTanks().get(0);
            if (tank.fill(fluid, FluidAction.SIMULATE) != fluid.getAmount() || !tank.isEmpty()
                    || tank.fill(fluid, FluidAction.EXECUTE) != fluid.getAmount()) throw new AssertionError("Rejected " + fluid.getFluid());
        }
        void upgrade(String id) {
            var part = BuiltInRegistries.ITEM.get(new ResourceLocation("thermal", id));
            int prior = machine.auramchronos$rate();
            if (!((EngineThermalReplay.Upgrade) machine).chronosSmoke$install(new ItemStack(part)) || machine.auramchronos$rate() <= prior)
                throw new AssertionError(id + " did not increase rate: " + machine);
        }
        int produced(Item item) {
            return items().getOutputSlots().stream().filter(slot -> slot.getItemStack().is(item)).mapToInt(slot -> slot.getCount()).sum();
        }
        boolean produced(FluidStack desired) {
            return tanks().getOutputTanks().stream().anyMatch(tank -> tank.getFluidStack().isFluidStackIdentical(desired));
        }
        String state() {
            var entity = (BlockEntity) machine;
            var result = new StringBuilder().append(machine.getScaledProgress(10000)).append(':').append(machine.auramchronos$remaining())
                    .append(':').append(machine.auramchronos$rate()).append(':').append(machine.getEnergyStorage().getStored())
                    .append(':').append(machine.auramchronos$active()).append(':').append(entity.getBlockState())
                    .append(':').append(counts.count("start")).append('/').append(counts.count("finish")).append('/').append(counts.count("roll"));
            for (int slot = 0; slot < machine.invSize(); slot++) {
                var stack = machine.getSlot(slot).getItemStack();
                if (!stack.isEmpty()) result.append(" i").append(slot).append(stack.save(new CompoundTag()));
            }
            for (int index = 0; index < tanks().getTanks(); index++) {
                var tank = tanks().getTank(index);
                if (!tank.isEmpty()) result.append(" t").append(index).append(tank.getFluidStack().writeToNBT(new CompoundTag()));
            }
            return result.toString();
        }
        boolean delivered(String id) {
            if (counts.count("start") != 1 || counts.count("finish") != 1 || machine.auramchronos$active()
                    || items().getInputSlots().stream().anyMatch(slot -> !slot.isEmpty())
                    || tanks().getInputTanks().stream().anyMatch(tank -> !tank.isEmpty())) return false;
            return switch (id) {
                case "bottler" -> produced(Items.WHITE_CONCRETE) == 1;
                case "brewer" -> produced(PotionFluid.getPotionAsFluid(1000, Potions.AWKWARD));
                case "centrifuge" -> produced(Items.MAGENTA_DYE) == 3;
                case "chiller" -> produced(Items.ICE) == 1;
                case "crystallizer" -> produced(Items.AMETHYST_CLUSTER) == 1;
                case "insolator" -> produced(Items.WHEAT) == 2 && (produced(Items.WHEAT_SEEDS) == 1 || produced(Items.WHEAT_SEEDS) == 2)
                        || produced(Items.SUGAR_CANE) == 2 || produced(Items.BAMBOO) == 3 || produced(Items.CARROT) >= 2 && produced(Items.CARROT) <= 3;
                case "pulverizer" -> counts.count("roll") == 2 && (produced(Items.BONE_MEAL) == 4 || produced(Items.BONE_MEAL) == 5);
                case "pyrolyzer" -> produced(Items.CHARCOAL) == 1 && produced(fluid("creosote", 125));
                case "refinery" -> produced(fluid("syrup", 500)) && produced(new FluidStack(Fluids.WATER, 500));
                case "sawmill" -> counts.count("roll") == 2 && produced(Items.MELON_SLICE) == 8 && produced(Items.MELON_SEEDS) <= 1;
                case "smelter" -> produced(Items.NETHERITE_INGOT) == 1;
                default -> throw new AssertionError("No product assertion for " + id);
            };
        }
    }

    private static FluidStack fluid(String id, int amount) {
        return new FluidStack(BuiltInRegistries.FLUID.get(new ResourceLocation("thermal", id)), amount);
    }

    private static void plant(Case trial) {
        try {
            var manager = Class.forName("cofh.thermal.core.util.managers.machine.InsolatorRecipeManager");
            var recipes = (List<?>) manager.getMethod("getRecipeList").invoke(manager.getMethod("instance").invoke(null));
            var type = Class.forName("cofh.thermal.lib.util.recipes.internal.IMachineRecipe");
            var input = type.getMethod("getInputItems");
            var fluids = type.getMethod("getInputFluids");
            var candidates = new LinkedHashMap<Item, FluidStack>();
            for (var recipe : recipes) {
                var seeds = (List<?>) input.invoke(recipe);
                var water = (List<?>) fluids.invoke(recipe);
                if (seeds.size() == 1 && water.size() == 1) {
                    var seed = (ItemStack) seeds.get(0);
                    if (seed.getCount() == 1 && !seed.hasTag()) candidates.put(seed.getItem(), (FluidStack) water.get(0));
                }
            }
            for (var crop : List.of(Items.WHEAT_SEEDS, Items.SUGAR_CANE, Items.BAMBOO, Items.CARROT)) {
                var water = candidates.get(crop);
                if (water == null || water.getFluid() != Fluids.WATER) continue;
                System.out.println("Chronos insolator: " + recipes.size() + " recipes, " + crop + " with " + water.getAmount() + " mB");
                trial.feed(crop, 1);
                trial.fill(water.copy());
                return;
            }
            throw new AssertionError("No ordinary insolator crop in " + recipes.size() + " recipes: " + candidates.keySet());
        } catch (ReflectiveOperationException failure) {
            throw new AssertionError(failure);
        }
    }

    private final Map<String, Case> cases = new LinkedHashMap<>();
    private final List<Map<String, String>> reference = new ArrayList<>();

    void attach(List<String> types, List<BlockEntity> machines, EngineWitness witness) {
        cases.clear();
        for (int index = 0; index < types.size(); index++) {
            var id = types.get(index);
            var recipe = switch (id) {
                case "furnace", "crucible", "press" -> null;
                case "bottler" -> "white concrete";
                case "brewer" -> "awkward potion";
                case "centrifuge" -> "redstone inhibited allium";
                case "chiller" -> "ice";
                case "crystallizer" -> "short water then amethyst cluster";
                case "insolator" -> "resonant crop, loaded water requirement";
                case "pulverizer" -> "invalid then bone meal, active rate change";
                case "pyrolyzer" -> "charcoal and creosote";
                case "refinery" -> "blocked then syrup and water";
                case "sawmill" -> "melon and seed draw";
                case "smelter" -> "short gold then netherite";
                default -> throw new AssertionError(id);
            };
            if (recipe != null) {
                var entity = machines.get(index);
                cases.put(id, new Case((Thermal.Station) entity, witness.watch(entity, this, "idle", recipe, "progress", "completion")));
            }
        }
    }

    void before(int turn) {
        if (turn == 12) {
            for (String id : List.of("crystallizer", "insolator", "brewer", "pyrolyzer"))
                cases.get(id).upgrade("upgrade_augment_3");
            for (int slot = 0; slot < 3; slot++) cases.get("crystallizer").upgrade("machine_speed_augment");
            for (var trial : cases.values()) trial.machine.getEnergyStorage().setEnergyStored(40000);
            cases.get("bottler").feed(Items.WHITE_CONCRETE_POWDER, 1);
            cases.get("bottler").fill(new FluidStack(Fluids.WATER, 1000));
            cases.get("brewer").feed(Items.NETHER_WART, 1);
            cases.get("brewer").fill(new FluidStack(Fluids.WATER, 1000));
            cases.get("centrifuge").machine.redstoneControl().setControl(1, ControlMode.HIGH);
            cases.get("centrifuge").feed(Items.ALLIUM, 1);
            cases.get("chiller").fill(new FluidStack(Fluids.WATER, 1000));
            cases.get("crystallizer").feed(Items.AMETHYST_SHARD, 1);
            cases.get("crystallizer").fill(new FluidStack(Fluids.WATER, 1999));
            plant(cases.get("insolator"));
            cases.get("pulverizer").feed(Items.BARRIER, 1);
            cases.get("pyrolyzer").feed(Items.OAK_LOG, 1);
            cases.get("refinery").fill(fluid("sap", 1000));
            var outputs = cases.get("refinery").tanks().getOutputTanks();
            for (var tank : outputs) tank.setFluidStack(new FluidStack(Fluids.WATER, tank.getCapacity()));
            cases.get("sawmill").feed(Items.MELON, 1);
            cases.get("smelter").feed(Items.GOLD_INGOT, 3);
            cases.get("smelter").items().getInputSlots().get(1).setItemStack(new ItemStack(Items.NETHERITE_SCRAP, 4));
        }
        if (turn == 35) {
            var crystal = cases.get("crystallizer");
            if (crystal.counts.count("start") != 0) throw new AssertionError("Premature crystallization");
            crystal.tanks().getInputTanks().get(0).getFluidStack().grow(1);
        }
        if (turn == 72) {
            for (String id : List.of("centrifuge", "pulverizer", "refinery", "smelter")) {
                var trial = cases.get(id);
                if (trial.counts.count("start") != 0) throw new AssertionError("Premature " + id + " " + trial.state());
            }
            cases.get("centrifuge").machine.redstoneControl().setPower(15);
            cases.get("pulverizer").feed(Items.BONE, 1);
            for (var tank : cases.get("refinery").tanks().getOutputTanks()) {
                int amount = tank.getAmount();
                if (tank.drain(amount, FluidAction.SIMULATE).getAmount() != amount || tank.getAmount() != amount
                        || tank.drain(amount, FluidAction.EXECUTE).getAmount() != amount) throw new AssertionError("Refinery drain");
            }
            cases.get("smelter").items().getInputSlots().get(0).getItemStack().grow(1);
        }
        if (turn == 98) {
            var mill = cases.get("pulverizer");
            if (!mill.machine.auramchronos$active()) throw new AssertionError("Pulverizer never started: " + mill.state());
            mill.upgrade("upgrade_augment_3");
        }
    }

    void after(int turn, boolean enabled) {
        var row = new LinkedHashMap<String, String>();
        for (var entry : cases.entrySet()) {
            var id = entry.getKey();
            var state = entry.getValue().state();
            if (enabled) {
                var expected = reference.get(turn - 1).get(id);
                if (EngineReplay.EXACT && !expected.equals(state)) throw new AssertionError(id + " turn " + turn + ": " + expected + " vs " + state);
            } else row.put(id, state);
        }
        if (!enabled) reference.add(row);
        if (turn != 404) return;
        var errors = new ArrayList<String>();
        cases.forEach((id, trial) -> {
            if (!trial.delivered(id) || enabled && trial.counts.count("check") > 6)
                errors.add(id + " " + trial.state() + " " + trial.counts.effects);
        });
        if (!errors.isEmpty()) throw new AssertionError("Thermal products: " + errors);
    }
}
