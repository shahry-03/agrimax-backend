-- ============================================================================
-- V6: Performance indexes for high-concurrency hot queries (100+ active users)
-- ============================================================================

-- Marketplace: listings, bids, deals
CREATE INDEX IF NOT EXISTS idx_sell_posts_status_created
    ON marketplace.sell_posts(status, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sell_posts_seller_created
    ON marketplace.sell_posts(seller_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_sell_posts_crop
    ON marketplace.sell_posts(crop_id);

CREATE INDEX IF NOT EXISTS idx_bids_buyer_created
    ON marketplace.bids(buyer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_bids_post_price
    ON marketplace.bids(post_id, bid_price DESC);

CREATE INDEX IF NOT EXISTS idx_bids_post_status
    ON marketplace.bids(post_id, status);

CREATE INDEX IF NOT EXISTS idx_deals_seller_created
    ON marketplace.deals(seller_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_deals_buyer_created
    ON marketplace.deals(buyer_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_deals_post
    ON marketplace.deals(post_id);

CREATE INDEX IF NOT EXISTS idx_deals_bid
    ON marketplace.deals(bid_id);

CREATE INDEX IF NOT EXISTS idx_deals_status
    ON marketplace.deals(status);

-- Fintech: wallet transactions & escrow lookups
CREATE INDEX IF NOT EXISTS idx_transactions_wallet_created
    ON fintech.transactions(wallet_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_escrow_buyer
    ON fintech.escrow(buyer_id);

CREATE INDEX IF NOT EXISTS idx_escrow_seller
    ON fintech.escrow(seller_id);

-- Notifications: ordered user feed
CREATE INDEX IF NOT EXISTS idx_notifications_user_created
    ON notification.notifications(user_id, created_at DESC);

-- Identity: OTP, sessions/refresh tokens, verification, 2FA backup codes, KYC
CREATE INDEX IF NOT EXISTS idx_otp_user_verified_created
    ON identity.otp_tokens(user_id, verified, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_refresh_tokens_active_lookup
    ON identity.refresh_tokens(user_id, revoked, expires_at);

CREATE INDEX IF NOT EXISTS idx_verification_tokens_user
    ON identity.verification_tokens(user_id);

CREATE INDEX IF NOT EXISTS idx_backup_codes_user
    ON identity.backup_codes(user_id);

CREATE INDEX IF NOT EXISTS idx_kyc_user_status
    ON identity.kyc_documents(user_id, status);

-- AI / RAG: ordered global knowledge scan
CREATE INDEX IF NOT EXISTS idx_kb_scope_created
    ON ai.knowledge_documents(scope, created_at DESC);
