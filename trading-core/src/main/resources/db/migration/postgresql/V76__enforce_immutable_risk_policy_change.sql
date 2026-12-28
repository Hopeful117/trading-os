CREATE TRIGGER immutable_account_risk_policy_change
    BEFORE UPDATE OR DELETE ON account_risk_policy_change
    FOR EACH ROW EXECUTE FUNCTION reject_trading_core_immutable_mutation();
