package com.sajedmc.auctionhouse.gui;

import com.sajedmc.auctionhouse.auction.ListingStatus;
import com.sajedmc.auctionhouse.sorting.SortMode;

/**
 * Per-player GUI navigation & filter state.
 */
public final class PlayerMenuSession {

    private int mainPage = 1;
    private String selectedCategory = "all";
    private SortMode sortMode = SortMode.NEWEST;
    private String searchQuery = "";
    private boolean awaitingChatSearch = false;

    private ListingStatus playerListingsFilter = ListingStatus.ACTIVE;
    private int playerListingsPage = 1;

    private boolean historySalesMode = false;
    private int historyPage = 1;

    private int recoveryPage = 1;

    private AdminTab adminTab = AdminTab.LISTINGS;
    private int adminPage = 1;
    private String adminSearch = "";

    public int getMainPage() { return mainPage; }
    public void setMainPage(int mainPage) { this.mainPage = Math.max(1, mainPage); }

    public String getSelectedCategory() { return selectedCategory; }
    public void setSelectedCategory(String selectedCategory) {
        this.selectedCategory = selectedCategory == null ? "all" : selectedCategory;
        this.mainPage = 1;
    }

    public SortMode getSortMode() { return sortMode; }
    public void setSortMode(SortMode sortMode) {
        this.sortMode = sortMode == null ? SortMode.NEWEST : sortMode;
        this.mainPage = 1;
    }

    public String getSearchQuery() { return searchQuery; }
    public void setSearchQuery(String searchQuery) {
        this.searchQuery = searchQuery == null ? "" : searchQuery.trim();
        this.mainPage = 1;
    }

    public boolean isAwaitingChatSearch() { return awaitingChatSearch; }
    public void setAwaitingChatSearch(boolean awaitingChatSearch) { this.awaitingChatSearch = awaitingChatSearch; }

    public ListingStatus getPlayerListingsFilter() { return playerListingsFilter; }
    public void setPlayerListingsFilter(ListingStatus filter) {
        this.playerListingsFilter = filter;
        this.playerListingsPage = 1;
    }

    public int getPlayerListingsPage() { return playerListingsPage; }
    public void setPlayerListingsPage(int page) { this.playerListingsPage = Math.max(1, page); }

    public boolean isHistorySalesMode() { return historySalesMode; }
    public void setHistorySalesMode(boolean salesMode) {
        this.historySalesMode = salesMode;
        this.historyPage = 1;
    }

    public int getHistoryPage() { return historyPage; }
    public void setHistoryPage(int historyPage) { this.historyPage = Math.max(1, historyPage); }

    public int getRecoveryPage() { return recoveryPage; }
    public void setRecoveryPage(int recoveryPage) { this.recoveryPage = Math.max(1, recoveryPage); }

    public AdminTab getAdminTab() { return adminTab; }
    public void setAdminTab(AdminTab adminTab) {
        this.adminTab = adminTab;
        this.adminPage = 1;
    }

    public int getAdminPage() { return adminPage; }
    public void setAdminPage(int adminPage) { this.adminPage = Math.max(1, adminPage); }

    public String getAdminSearch() { return adminSearch; }
    public void setAdminSearch(String adminSearch) {
        this.adminSearch = adminSearch == null ? "" : adminSearch.trim();
        this.adminPage = 1;
    }

    public enum AdminTab {
        LISTINGS,
        SUSPICIOUS,
        TRANSACTIONS,
        SAGAS
    }
}
