package com.terrafront.client.map;

import com.mojang.blaze3d.vertex.PoseStack;
import com.terrafront.Terrafront;
import com.terrafront.client.faction.FactionClientState;
import com.terrafront.client.faction.FactionPanel;
import com.terrafront.mission.SubRegionMission;
import com.terrafront.network.AbandonClaimPayload;
import com.terrafront.network.CollapseRegionPayload;
import com.terrafront.network.LaunchAttackPayload;
import com.terrafront.network.RequestRegionDetailsPayload;
import com.terrafront.network.faction.RequestFactionDataPayload;
import com.terrafront.region.BaseTier;
import com.terrafront.region.Faction;
import com.terrafront.region.army.ClusterArmy;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Owns strategic map campaign action buttons, subregion mission selectors, tab switchers,
 * and client-side attack/defense/collapse/cancel actions.
 */
public final class MapActionPanelController {
    private final RegionMapState state;
    private final RegionMapRenderer renderer;
    private final FactionPanel factionPanel;

    private Button launchAttackButton;
    private Button defendAreaButton;
    private Button confirmCampaignButton;
    private Button collapseRegionButton;
    private Button abandonClaimButton;
    private Button mapTabButton;
    private Button logsTabButton;
    private Button factionTabButton;
    private final Button[] subRegionMissionButtons = new Button[4];
    private Consumer<SelectedRegion> onEnterTacticalView = sel -> {};
    private Runnable onExitTacticalView = () -> {};

    public MapActionPanelController(RegionMapState state, RegionMapRenderer renderer, FactionPanel factionPanel) {
        this.state = state;
        this.renderer = renderer;
        this.factionPanel = factionPanel;
    }

    public void setTacticalViewCallbacks(Consumer<SelectedRegion> onEnter, Runnable onExit) {
        this.onEnterTacticalView = onEnter != null ? onEnter : sel -> {};
        this.onExitTacticalView = onExit != null ? onExit : () -> {};
    }

    public void createActionButtons(
            MapViewport viewport,
            @Nullable HandheldTerminalLayout.Layout handheldLayout,
            Function<Button, Button> widgetAdder
    ) {
        int rightLeft = viewport.rightPanelLeft();
        int rightWidth = viewport.rightPanelWidth();
        int top = viewport.mapTop() + 4;
        int btnHeight = Math.clamp((int) (viewport.mapSize() * 0.08D), 16, 22);

        launchAttackButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.action.launch_attack"),
                b -> onLaunchAttack())
                .bounds(rightLeft, top, rightWidth, btnHeight)
                .build());
        launchAttackButton.visible = false;

        defendAreaButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.action.defend_area"),
                b -> onDefendArea())
                .bounds(rightLeft, top, rightWidth, btnHeight)
                .build());
        defendAreaButton.visible = false;

        abandonClaimButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.action.abandon_claim"),
                b -> onAbandonClaim())
                .bounds(rightLeft, top, rightWidth, btnHeight)
                .build());
        abandonClaimButton.visible = false;
        abandonClaimButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.abandon_claim")));

        // 1x4 vertical stack of square buttons leaving room for Confirm + Collapse/Cancel rows underneath
        int btnGap = 4;
        int availableH = viewport.mapSize() - 4;
        int maxStackBtnH = Math.max(18, (availableH - (btnHeight * 2) - 6 * btnGap) / 4);
        int btnSize = Math.min(rightWidth, maxStackBtnH);

        for (int i = 0; i < 4; i++) {
            int subX = i % 2;
            int subZ = i / 2;
            int btnY = top + i * (btnSize + btnGap);
            int index = i;
            subRegionMissionButtons[i] = widgetAdder.apply(new RegionMapScreen.SubRegionMissionButton(
                    rightLeft, btnY, rightWidth, btnSize,
                    Component.literal(String.format("(%d,%d)", subX, subZ)),
                    b -> toggleSubRegionMission(index)));
            subRegionMissionButtons[i].visible = false;
        }

        // Confirm campaign button below the 4 subregion buttons
        int confirmY = top + 4 * (btnSize + btnGap) + btnGap;
        confirmCampaignButton = widgetAdder.apply(Button.builder(
                Component.translatable("screen.terrafront.action.confirm_campaign"),
                b -> onConfirmCampaign())
                .bounds(rightLeft, confirmY, rightWidth, btnHeight)
                .build());
        confirmCampaignButton.visible = false;

        int collapseY = confirmY + btnHeight + btnGap;
        collapseRegionButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.action.collapse_region"),
                b -> onCollapseRegion())
                .bounds(rightLeft, collapseY, rightWidth, btnHeight)
                .build());
        collapseRegionButton.visible = false;

        boolean isCommandTerminal = state.isCommandTerminalMap();
        boolean isHandheldTerminal = state.getViewType() == com.terrafront.map.MapViewType.SCOUT;
        if (isHandheldTerminal && handheldLayout != null) {
            HandheldTerminalLayout.ButtonRect mapRect = handheldLayout.mapButton();
            HandheldTerminalLayout.ButtonRect intelRect = handheldLayout.intelButton();
            HandheldTerminalLayout.ButtonRect factionRect = handheldLayout.factionButton();

            mapTabButton = widgetAdder.apply(new TransparentTabButton(
                    HandheldTerminalAnimator.TabButton.MAP,
                    mapRect.x(), mapRect.y(), mapRect.width(), mapRect.height(),
                    Component.translatable("screen.terrafront.tab.map_view"),
                    b -> {
                        HandheldTerminalAnimator.triggerButtonPress(HandheldTerminalAnimator.TabButton.MAP);
                        state.setActiveTab(RegionMapState.ActiveTab.MAP_VIEW);
                        updateActionButtons();
                    }));

            logsTabButton = widgetAdder.apply(new TransparentTabButton(
                    HandheldTerminalAnimator.TabButton.INTEL,
                    intelRect.x(), intelRect.y(), intelRect.width(), intelRect.height(),
                    Component.translatable("screen.terrafront.tab.intel"),
                    b -> {
                        HandheldTerminalAnimator.triggerButtonPress(HandheldTerminalAnimator.TabButton.INTEL);
                        state.setActiveTab(RegionMapState.ActiveTab.INTELLIGENCE_LOGS);
                        onExitTacticalView.run();
                        updateActionButtons();
                    }));

            factionTabButton = widgetAdder.apply(new TransparentTabButton(
                    HandheldTerminalAnimator.TabButton.FACTION,
                    factionRect.x(), factionRect.y(), factionRect.width(), factionRect.height(),
                    Component.translatable("screen.terrafront.tab.faction"),
                    b -> {
                        HandheldTerminalAnimator.triggerButtonPress(HandheldTerminalAnimator.TabButton.FACTION);
                        state.setActiveTab(RegionMapState.ActiveTab.FACTION);
                        updateActionButtons();
                        PacketDistributor.sendToServer(new RequestFactionDataPayload());
                    }));
        } else {
            int tabY = isCommandTerminal ? 6 : viewport.frameTop() + 3;
            int tabLeft = isCommandTerminal ? 8 : viewport.frameLeft() + 6;
            int tabWidth = Math.clamp((int) (viewport.frameWidth() * (isCommandTerminal ? 0.14D : 0.12D)), 60, 90);
            mapTabButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.tab.map_view"), b -> {
                state.setActiveTab(RegionMapState.ActiveTab.MAP_VIEW);
                updateActionButtons();
            }).bounds(tabLeft, tabY, tabWidth, 18).build());

            logsTabButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.tab.intel"), b -> {
                state.setActiveTab(RegionMapState.ActiveTab.INTELLIGENCE_LOGS);
                onExitTacticalView.run();
                updateActionButtons();
            }).bounds(tabLeft + 4 + tabWidth, tabY, tabWidth, 18).build());

            if (!isCommandTerminal) {
                int factionTabX = viewport.frameLeft() + viewport.frameWidth() - tabWidth - 6;
                factionTabButton = widgetAdder.apply(Button.builder(Component.translatable("screen.terrafront.tab.faction"), b -> {
                    state.setActiveTab(RegionMapState.ActiveTab.FACTION);
                    updateActionButtons();
                    PacketDistributor.sendToServer(new RequestFactionDataPayload());
                }).bounds(factionTabX, tabY, tabWidth, 18).build());
            } else {
                factionTabButton = null;
                if (state.getActiveTab() == RegionMapState.ActiveTab.FACTION) {
                    state.setActiveTab(RegionMapState.ActiveTab.MAP_VIEW);
                }
            }
        }

        updateActionButtons();
    }

    private void toggleSubRegionMission(int index) {
        state.toggleSubRegionMission(index);
        if (subRegionMissionButtons[index] != null) {
            subRegionMissionButtons[index].setMessage(buildSubRegionLabel(index));
        }
    }

    private boolean isDefense(SelectedRegion sel) {
        if (sel == null) return false;
        String myFaction = FactionClientState.get().getFactionName();
        boolean isOwnFaction = !myFaction.isEmpty() && myFaction.equalsIgnoreCase(sel.playerFactionName());

        if (sel.underSiege() && sel.attacker() != Faction.HUMANITY && sel.attacker() != Faction.UNCLAIMED) {
            // Case 1: Territory owned by player's faction
            if (sel.owner() == Faction.HUMANITY && isOwnFaction) {
                return true;
            }
            // Case 2: Territory is UNCLAIMED wilderness under AI siege
            if (sel.owner() == Faction.UNCLAIMED) {
                if (isOwnFaction) {
                    return true;
                }
                if (sel.playerFactionName().isEmpty() && sel.regionReachable()) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean isAttack(SelectedRegion sel) {
        if (sel == null) return false;
        if (isDefense(sel)) return false;
        if (sel.owner() == Faction.UNCLAIMED) return false;

        String myFaction = FactionClientState.get().getFactionName();
        if (myFaction.isEmpty()) return false;

        boolean isAttacker = sel.underSiege() && sel.attacker() == Faction.HUMANITY && myFaction.equalsIgnoreCase(sel.attackerFactionName());
        if (sel.underSiege() && !isAttacker) return false;

        if (sel.owner() == Faction.HUMANITY) {
            return !sel.playerFactionName().isEmpty()
                    && !sel.playerFactionName().equalsIgnoreCase(myFaction);
        }

        return sel.conqueredMask() != 0xF;
    }

    private Component buildSubRegionLabel(int index) {
        int subX = index % 2;
        int subZ = index / 2;
        SelectedRegion sel = state.getSelectedRegion();
        if (sel != null && sel.isFieldBattle()) {
            return Component.translatable("screen.terrafront.subregion.field_label", subX, subZ);
        }
        if (sel != null && sel.hasArmy() && sel.baseTier() == BaseTier.BASE_TIER_0) {
            Component armyName = ClusterArmy.formatArmyDisplayName(
                    sel.owner(), sel.armyOrdinalIndex(), sel.armyEpithetIndex());
            return armyName.copy().append("\n").append(Component.translatable("screen.terrafront.army_field_battle"));
        }
        boolean isDefense = isDefense(sel);
        if (sel != null) {
            int bit = subZ * 2 + subX;
            if ((sel.conqueredMask() & (1 << bit)) != 0) {
                return Component.translatable(
                        isDefense ? "screen.terrafront.subregion.defended_label" : "screen.terrafront.subregion.secured_label",
                        subX, subZ);
            }
            if (isDefense && (sel.lostMask() & (1 << bit)) != 0) {
                return Component.translatable("screen.terrafront.subregion.lost_label", subX, subZ);
            }
            if ((sel.reachableMask() & (1 << bit)) == 0) {
                return Component.translatable(
                        isDefense ? "screen.terrafront.subregion.backline_label" : "screen.terrafront.subregion.blocked_label",
                        subX, subZ);
            }
        }
        SubRegionMission[] missions = (sel != null) ? state.getCachedMissions(sel.regionX(), sel.regionZ()) : null;
        Component label = (missions != null && index < missions.length)
                ? missions[index].displayLabel()
                : Component.translatable("screen.terrafront.subregion.mission_fallback");
        return Component.literal("(" + subX + "," + subZ + ")\n").append(label);
    }

    public boolean isRegionActivatedForMissions(SelectedRegion sel) {
        if (sel == null || sel.isFieldBattle() || !state.hasIntel() || !state.getViewType().canLaunchAttacks()) {
            return false;
        }
        if (state.getViewType().hasFogOfWar() && !sel.isVisited()) {
            return false;
        }
        boolean isDefense = isDefense(sel);
        String myFaction = FactionClientState.get().getFactionName();
        boolean isAttacker = !myFaction.isEmpty()
                && sel.attacker() == Faction.HUMANITY
                && myFaction.equalsIgnoreCase(sel.attackerFactionName());
        if (sel.underSiege() && !isDefense && !isAttacker) {
            return false;
        }
        return isDefense
                || state.isRegionLocallyStaged(sel.regionX(), sel.regionZ())
                || sel.underSiege();
    }

    public void updateActionButtons() {
        boolean isMapView = state.getActiveTab() == RegionMapState.ActiveTab.MAP_VIEW;
        boolean isFaction = state.getActiveTab() == RegionMapState.ActiveTab.FACTION;
        factionPanel.setPanelVisible(isFaction);

        if (mapTabButton != null) mapTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.MAP_VIEW);
        if (logsTabButton != null) logsTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.INTELLIGENCE_LOGS);
        if (factionTabButton != null) factionTabButton.active = !isFaction;

        SelectedRegion selectedRegion = state.getSelectedRegion();

        if (!state.hasIntel() || !state.getViewType().canLaunchAttacks() || !isMapView || selectedRegion == null || (state.getViewType().hasFogOfWar() && !selectedRegion.isVisited())) {
            hideAllCampaignButtons();
            return;
        }

        boolean inFaction = FactionClientState.get().isInFaction();

        if (selectedRegion.isFieldBattle()) {
            if (launchAttackButton != null) { launchAttackButton.visible = false; launchAttackButton.setTooltip(null); }
            if (defendAreaButton != null) defendAreaButton.visible = false;
            if (confirmCampaignButton != null) { confirmCampaignButton.visible = false; confirmCampaignButton.setTooltip(null); }
            if (collapseRegionButton != null) { collapseRegionButton.visible = false; collapseRegionButton.setTooltip(null); }

            if (subRegionMissionButtons[0] != null) {
                subRegionMissionButtons[0].visible = true;
                subRegionMissionButtons[0].active = false;
                subRegionMissionButtons[0].setMessage(Component.translatable("hud.terrafront.field_battle"));
            }
            for (int i = 1; i < 4; i++) {
                if (subRegionMissionButtons[i] != null) subRegionMissionButtons[i].visible = false;
            }
            return;
        }

        boolean isDefense = isDefense(selectedRegion);
        boolean isAttack = isAttack(selectedRegion);

        String myFaction = FactionClientState.get().getFactionName();
        boolean isAttacker = !myFaction.isEmpty() && selectedRegion.attacker() == Faction.HUMANITY && myFaction.equalsIgnoreCase(selectedRegion.attackerFactionName());

        // Protect regions currently in war: rival factions cannot attack or override campaign
        if (selectedRegion.underSiege() && !isDefense && !isAttacker) {
            boolean isUnreachableWilderness = selectedRegion.owner() == Faction.UNCLAIMED
                    && selectedRegion.attacker() != Faction.HUMANITY
                    && selectedRegion.attacker() != Faction.UNCLAIMED
                    && selectedRegion.playerFactionName().isEmpty()
                    && !selectedRegion.regionReachable();
            if (isUnreachableWilderness) {
                if (launchAttackButton != null) { launchAttackButton.visible = false; launchAttackButton.setTooltip(null); }
                if (defendAreaButton != null) {
                    defendAreaButton.visible = true;
                    defendAreaButton.active = false;
                    defendAreaButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_own_bordering")));
                }
            } else {
                if (launchAttackButton != null) {
                    launchAttackButton.visible = true;
                    launchAttackButton.active = false;
                    launchAttackButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.region_in_war")));
                }
                if (defendAreaButton != null) defendAreaButton.visible = false;
            }
            if (confirmCampaignButton != null) { confirmCampaignButton.visible = false; confirmCampaignButton.setTooltip(null); }
            if (collapseRegionButton != null) { collapseRegionButton.visible = false; collapseRegionButton.setTooltip(null); }
            for (int i = 0; i < 4; i++) {
                if (subRegionMissionButtons[i] != null) subRegionMissionButtons[i].visible = false;
            }
            if (mapTabButton != null) mapTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.MAP_VIEW);
            if (logsTabButton != null) logsTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.INTELLIGENCE_LOGS);
            return;
        }

        boolean isActivated = isDefense
                || state.isRegionLocallyStaged(selectedRegion.regionX(), selectedRegion.regionZ())
                || selectedRegion.underSiege();

        if (!isActivated) {
            launchAttackButton.visible = isAttack;
            boolean canAttack = inFaction && selectedRegion.regionReachable() && selectedRegion.playerInFactionRegion();
            launchAttackButton.active = canAttack;
            if (!inFaction) {
                launchAttackButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_be_in_faction")));
            } else if (!selectedRegion.regionReachable()) {
                launchAttackButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_own_bordering")));
            } else if (!selectedRegion.playerInFactionRegion()) {
                launchAttackButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_be_in_allied")));
            } else {
                launchAttackButton.setTooltip(null);
            }
            defendAreaButton.visible = false;
            boolean showAbandon = inFaction
                    && !selectedRegion.underSiege()
                    && selectedRegion.owner() == Faction.HUMANITY
                    && selectedRegion.claimStage() == com.terrafront.claim.ClaimStage.SEMI_OWNED
                    && !myFaction.isEmpty()
                    && myFaction.equalsIgnoreCase(selectedRegion.playerFactionName());
            if (abandonClaimButton != null) {
                abandonClaimButton.visible = showAbandon;
                abandonClaimButton.active = showAbandon;
            }
            if (confirmCampaignButton != null) { confirmCampaignButton.visible = false; confirmCampaignButton.setTooltip(null); }
            if (collapseRegionButton != null) { collapseRegionButton.visible = false; collapseRegionButton.setTooltip(null); }
            for (int i = 0; i < 4; i++) {
                if (subRegionMissionButtons[i] != null) subRegionMissionButtons[i].visible = false;
            }
        } else {
            launchAttackButton.visible = false;
            launchAttackButton.setTooltip(null);
            defendAreaButton.visible = false;
            if (abandonClaimButton != null) { abandonClaimButton.visible = false; }

            Faction enemyFaction = isDefense ? selectedRegion.attacker() : selectedRegion.owner();
            if (enemyFaction == null || enemyFaction == Faction.HUMANITY || enemyFaction == Faction.UNCLAIMED) {
                enemyFaction = Faction.PILLAGER_CONQUERORS;
            }

            state.getOrGenerateMissions(
                    selectedRegion.regionX(), selectedRegion.regionZ(),
                    enemyFaction, selectedRegion.baseTier(),
                    selectedRegion.resistance(), selectedRegion.stability(),
                    selectedRegion.missionSeed(), selectedRegion.baseSeed(), selectedRegion.baseAnchor(), isDefense);

            boolean isArmyRegion = selectedRegion.hasArmy() && selectedRegion.baseTier() == BaseTier.BASE_TIER_0;

            for (int i = 0; i < 4; i++) {
                if (subRegionMissionButtons[i] != null) {
                    if (isArmyRegion && i > 0) {
                        subRegionMissionButtons[i].visible = false;
                        continue;
                    }
                    int sx = i % 2;
                    int sz = i / 2;
                    int bit = sz * 2 + sx;
                    int settledMask = selectedRegion.conqueredMask() | (isDefense ? selectedRegion.lostMask() : 0);
                    boolean isSettled = (settledMask & (1 << bit)) != 0;
                    boolean reachable = (selectedRegion.reachableMask() & (1 << bit)) != 0;
                    subRegionMissionButtons[i].visible = true;

                    if (isArmyRegion) {
                        boolean buttonActive = com.terrafront.region.army.FieldArmyConfig.isArmyMissionButtonEnabled(
                                inFaction,
                                selectedRegion.regionReachable(),
                                selectedRegion.underSiege(),
                                selectedRegion.existingSiegeMask(),
                                selectedRegion.conqueredMask());
                        subRegionMissionButtons[i].active = buttonActive;
                        if (!buttonActive) {
                            state.setSubRegionMissionToggled(i, false);
                        }
                    } else if (isSettled || !reachable) {
                        subRegionMissionButtons[i].active = false;
                        state.setSubRegionMissionToggled(i, false);
                    } else {
                        subRegionMissionButtons[i].active = inFaction;
                    }
                    subRegionMissionButtons[i].setMessage(buildSubRegionLabel(i));

                    if (isArmyRegion) {
                        subRegionMissionButtons[i].setTooltip(Tooltip.create(
                                Component.translatable("screen.terrafront.army_field_battle.desc")));
                    } else {
                        SubRegionMission[] missions = state.getCachedMissions(selectedRegion.regionX(), selectedRegion.regionZ());
                        if (missions != null && i < missions.length && missions[i] != null) {
                            subRegionMissionButtons[i].setTooltip(Tooltip.create(
                                    Component.translatable("screen.terrafront.subregion.tooltip", sx, sz, missions[i].displayLabel(), missions[i].localizedDescription())));
                        } else {
                            subRegionMissionButtons[i].setTooltip(null);
                        }
                    }
                }
            }

            int launchableMask = isArmyRegion
                    ? com.terrafront.region.army.FieldArmyConfig.computeArmyLaunchableMask(
                            selectedRegion.underSiege(),
                            selectedRegion.existingSiegeMask(),
                            selectedRegion.conqueredMask())
                    : (isDefense
                        ? (selectedRegion.reachableMask() & ~selectedRegion.conqueredMask() & ~selectedRegion.lostMask() & ~selectedRegion.existingSiegeMask())
                        : (selectedRegion.reachableMask() & ~selectedRegion.conqueredMask() & ~selectedRegion.existingSiegeMask()));

            if (confirmCampaignButton != null) {
                confirmCampaignButton.visible = true;
                boolean requiresAlliedStanding = !isDefense
                        || (selectedRegion.owner() == Faction.UNCLAIMED && selectedRegion.playerFactionName().isEmpty());
                boolean canConfirm = inFaction && launchableMask != 0;
                if (!isDefense) {
                    canConfirm = canConfirm && selectedRegion.regionReachable();
                }
                if (requiresAlliedStanding) {
                    canConfirm = canConfirm && selectedRegion.playerInFactionRegion();
                }
                confirmCampaignButton.active = canConfirm;
                if (!inFaction) {
                    confirmCampaignButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_be_in_faction")));
                } else if (!isDefense && !selectedRegion.regionReachable()) {
                    confirmCampaignButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_own_bordering")));
                } else if (requiresAlliedStanding && !selectedRegion.playerInFactionRegion()) {
                    confirmCampaignButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.must_be_in_allied")));
                } else if (launchableMask == 0) {
                    confirmCampaignButton.setTooltip(Tooltip.create(Component.translatable("screen.terrafront.tooltip.no_remaining_missions")));
                } else {
                    confirmCampaignButton.setTooltip(null);
                }
                if (isDefense) {
                    confirmCampaignButton.setMessage(Component.translatable("screen.terrafront.action.confirm_defence"));
                } else {
                    confirmCampaignButton.setMessage(Component.translatable("screen.terrafront.action.confirm_attack"));
                }
            }

            boolean showCollapse = !isDefense && isAttacker && selectedRegion.underSiege() && selectedRegion.readyToCollapse();
            if (collapseRegionButton != null) {
                collapseRegionButton.visible = showCollapse;
                collapseRegionButton.active = showCollapse && inFaction;
                collapseRegionButton.setTooltip(showCollapse
                        ? Tooltip.create(Component.translatable("screen.terrafront.tooltip.collapse_region"))
                        : null);
            }
        }

        if (mapTabButton != null) mapTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.MAP_VIEW);
        if (logsTabButton != null) logsTabButton.active = (state.getActiveTab() != RegionMapState.ActiveTab.INTELLIGENCE_LOGS);
    }

    private void hideAllCampaignButtons() {
        if (launchAttackButton != null) { launchAttackButton.visible = false; launchAttackButton.setTooltip(null); }
        if (defendAreaButton != null) defendAreaButton.visible = false;
        if (abandonClaimButton != null) abandonClaimButton.visible = false;
        if (confirmCampaignButton != null) { confirmCampaignButton.visible = false; confirmCampaignButton.setTooltip(null); }
        if (collapseRegionButton != null) { collapseRegionButton.visible = false; collapseRegionButton.setTooltip(null); }
        for (int i = 0; i < 4; i++) {
            if (subRegionMissionButtons[i] != null) subRegionMissionButtons[i].visible = false;
        }
    }

    private void onLaunchAttack() {
        SelectedRegion selectedRegion = state.getSelectedRegion();
        if (selectedRegion != null
                && (state.isDebugMap() || selectedRegion.isVisited())
                && !selectedRegion.underSiege()
                && selectedRegion.regionReachable()
                && selectedRegion.playerInFactionRegion()) {

            String myFaction = FactionClientState.get().getFactionName();
            boolean isRivalHumanity = (selectedRegion.owner() == Faction.HUMANITY)
                    && !myFaction.isEmpty()
                    && !selectedRegion.playerFactionName().isEmpty()
                    && !selectedRegion.playerFactionName().equalsIgnoreCase(myFaction);

            if (isRivalHumanity) {
                // Humanity vs Humanity is NOT subregion based! Immediately launch Field Battle!
                PacketDistributor.sendToServer(new LaunchAttackPayload(
                        selectedRegion.regionX(), selectedRegion.regionZ(), 0, 0, 0xF));
                state.setCampaignConfirmed(true);
                updateActionButtons();
                renderer.markTextureDirty();
                return;
            }

            if (selectedRegion.owner() != Faction.HUMANITY && selectedRegion.owner() != Faction.UNCLAIMED) {
                state.stageRegionForAttack(selectedRegion.regionX(), selectedRegion.regionZ());
                state.setCampaignConfirmed(false);

                state.getOrGenerateMissions(
                        selectedRegion.regionX(), selectedRegion.regionZ(),
                        selectedRegion.owner(), selectedRegion.baseTier(),
                        selectedRegion.resistance(), selectedRegion.stability(),
                        selectedRegion.missionSeed(), selectedRegion.baseSeed(), selectedRegion.baseAnchor(), false);

                for (int i = 0; i < 4; i++) {
                    state.setSubRegionMissionToggled(i, false);
                    if (subRegionMissionButtons[i] != null) {
                        subRegionMissionButtons[i].setMessage(buildSubRegionLabel(i));
                    }
                }
                updateActionButtons();
                renderer.markTextureDirty();
                onEnterTacticalView.accept(selectedRegion);
            }
        }
    }

    private void onAbandonClaim() {
        SelectedRegion selectedRegion = state.getSelectedRegion();
        if (selectedRegion == null
                || selectedRegion.underSiege()
                || selectedRegion.owner() != Faction.HUMANITY
                || selectedRegion.claimStage() != com.terrafront.claim.ClaimStage.SEMI_OWNED) {
            return;
        }
        PacketDistributor.sendToServer(new AbandonClaimPayload(selectedRegion.regionX(), selectedRegion.regionZ()));
        if (abandonClaimButton != null) {
            abandonClaimButton.active = false;
        }
        renderer.markTextureDirty();
        PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                selectedRegion.regionX(), selectedRegion.regionZ(),
                selectedRegion.subX(), selectedRegion.subZ(), state.getViewType()));
    }

    private void onCollapseRegion() {
        SelectedRegion selectedRegion = state.getSelectedRegion();
        if (selectedRegion == null || !selectedRegion.underSiege() || !selectedRegion.readyToCollapse()) {
            return;
        }
        PacketDistributor.sendToServer(new CollapseRegionPayload(
                selectedRegion.regionX(), selectedRegion.regionZ()));
        state.clearStagedRegion();
        state.resetSubRegionToggles();
        state.setCampaignConfirmed(false);
        state.clearConfirmedSubMask(selectedRegion.regionX(), selectedRegion.regionZ());
        if (collapseRegionButton != null) {
            collapseRegionButton.active = false;
        }
        onExitTacticalView.run();
        renderer.markTextureDirty();
        PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                selectedRegion.regionX(), selectedRegion.regionZ(),
                selectedRegion.subX(), selectedRegion.subZ(), state.getViewType()));
    }

    private void onConfirmCampaign() {
        SelectedRegion selectedRegion = state.getSelectedRegion();
        if (selectedRegion == null || !(state.isDebugMap() || selectedRegion.isVisited())) {
            return;
        }

        boolean isDefense = isDefense(selectedRegion);
        boolean isAttack = isAttack(selectedRegion);
        String myFaction = FactionClientState.get().getFactionName();
        boolean isAttacker = !myFaction.isEmpty() && selectedRegion.attacker() == Faction.HUMANITY && myFaction.equalsIgnoreCase(selectedRegion.attackerFactionName());

        if (!isDefense && !isAttack && !isAttacker) {
            return;
        }

        boolean requiresAlliedStanding = !isDefense
                || (selectedRegion.owner() == Faction.UNCLAIMED && selectedRegion.playerFactionName().isEmpty());
        if (requiresAlliedStanding && !selectedRegion.playerInFactionRegion()) {
            return;
        }
        if (isAttack && !selectedRegion.regionReachable()) {
            return;
        }

        int subMask = 0;
        if (selectedRegion.hasArmy() && selectedRegion.baseTier() == BaseTier.BASE_TIER_0) {
            if (state.isSubRegionMissionToggled(0)) {
                subMask = 0xF;
            }
        } else {
            int settledMask = selectedRegion.conqueredMask() | (isDefense ? selectedRegion.lostMask() : 0);
            for (int i = 0; i < 4; i++) {
                int sx = i % 2;
                int sz = i / 2;
                int bit = sz * 2 + sx;
                if ((settledMask & (1 << bit)) == 0
                        && (selectedRegion.reachableMask() & (1 << bit)) != 0
                        && state.isSubRegionMissionToggled(i)) {
                    subMask |= (1 << bit);
                }
            }
        }
        if (subMask == 0) {
            Terrafront.LOGGER.warn("No sub-region missions selected! Toggle at least one mission before confirming.");
            return;
        }

        Terrafront.LOGGER.info("Confirming campaign on region ({}, {}) with mission mask {}",
                selectedRegion.regionX(), selectedRegion.regionZ(), subMask);
        PacketDistributor.sendToServer(new LaunchAttackPayload(
                selectedRegion.regionX(), selectedRegion.regionZ(), selectedRegion.subX(), selectedRegion.subZ(), subMask));

        state.clearStagedRegion();
        state.setCampaignConfirmed(true);
        state.setConfirmedSubMask(selectedRegion.regionX(), selectedRegion.regionZ(), subMask);
        state.resetSubRegionToggles();

        updateActionButtons();
        renderer.markTextureDirty();

        PacketDistributor.sendToServer(new RequestRegionDetailsPayload(
                selectedRegion.regionX(), selectedRegion.regionZ(),
                selectedRegion.subX(), selectedRegion.subZ(), state.getViewType()));
    }

    private void onDefendArea() {
        SelectedRegion selectedRegion = state.getSelectedRegion();
        if (selectedRegion != null && selectedRegion.underSiege()) {
            state.resetSubRegionToggles();
            updateActionButtons();
        }
    }

    public void renderSubRegionButtonBorders(GuiGraphics graphics) {
        SelectedRegion sel = state.getSelectedRegion();
        if (sel == null) return;
        boolean isActivated = state.isRegionLocallyStaged(sel.regionX(), sel.regionZ()) || sel.underSiege();
        if (!isActivated) return;

        boolean isDefense = isDefense(sel);

        for (int i = 0; i < 4; i++) {
            Button btn = subRegionMissionButtons[i];
            if (btn == null || !btn.visible) continue;

            int sx = i % 2;
            int sz = i / 2;
            int bit = sz * 2 + sx;

            int settledMask = sel.conqueredMask() | (isDefense ? sel.lostMask() : 0);
            if ((settledMask & (1 << bit)) != 0) continue;

            boolean isConfirmedActive = (sel.underSiege() && ((sel.existingSiegeMask() & (1 << bit)) != 0))
                    || state.isSubRegionConfirmed(sel.regionX(), sel.regionZ(), i);

            boolean isToggled = state.isSubRegionMissionToggled(i);

            if (isConfirmedActive) {
                drawButtonBorder(graphics, btn, 0xFF00BB00);
            } else if (isToggled) {
                drawButtonBorder(graphics, btn, 0xFFCC0000);
            }
        }
    }

    private void drawButtonBorder(GuiGraphics graphics, Button btn, int color) {
        int x = btn.getX();
        int y = btn.getY();
        int w = btn.getWidth();
        int h = btn.getHeight();
        graphics.fill(x,         y,         x + w,     y + 1,     color);
        graphics.fill(x,         y + h - 1, x + w,     y + h,     color);
        graphics.fill(x,         y,         x + 1,     y + h,     color);
        graphics.fill(x + w - 1, y,         x + w,     y + h,     color);
    }

    /** Text-only transparent button aligned over the 3D handheld terminal's physical bezel buttons. */
    private static final class TransparentTabButton extends Button {
        private final HandheldTerminalAnimator.TabButton tabButton;

        TransparentTabButton(
                HandheldTerminalAnimator.TabButton tabButton,
                int x, int y, int width, int height,
                Component message,
                OnPress onPress
        ) {
            super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
            this.tabButton = tabButton;
        }

        @Override
        public void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            float press = Math.clamp(HandheldTerminalAnimator.getButtonPressProgress(tabButton), 0.0F, 1.0F);
            if (press > 0.01F) {
                int shadeAlpha = Math.round(0x44 * press);
                graphics.fill(this.getX(), this.getY(),
                        this.getX() + this.getWidth(), this.getY() + this.getHeight(), shadeAlpha << 24);
            }

            Font font = Minecraft.getInstance().font;
            Component label = this.getMessage();
            int textW = Math.max(1, font.width(label));
            int availW = Math.max(8, this.getWidth() - 4);
            int availH = Math.max(6, this.getHeight() - 2);
            float scale = Math.min(1.0F, Math.min(availW / (float) textW, availH / (float) font.lineHeight));

            // !active indicates the currently selected tab
            int color = !this.active ? 0xFFFFE082 : (this.isHoveredOrFocused() ? 0xFFFFFFFF : 0xFFD0D8E0);
            float cx = this.getX() + this.getWidth() * 0.5F;
            float cy = this.getY() + this.getHeight() * 0.5F + press;

            PoseStack pose = graphics.pose();
            pose.pushPose();
            pose.translate(cx, cy, 0.0F);
            pose.scale(scale, scale, 1.0F);
            graphics.drawString(font, label, Math.round(-textW * 0.5F), Math.round(-font.lineHeight * 0.5F), color, true);
            pose.popPose();
        }
    }
}
