package br.com.ateliedigital.accounts.integration.abacatepay;

public interface WithdrawalGateway {
    record Request(String subAccountId, long amount, String externalId) {}
    record Result(String providerId, String subAccountId, String externalId, long amount,
                  long fee, long netAmount, String status, boolean development) {}
    Result withdraw(Request request);
}
