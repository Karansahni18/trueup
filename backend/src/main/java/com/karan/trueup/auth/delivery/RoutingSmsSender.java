package com.karan.trueup.auth.delivery;

/** Indian numbers go to the Indian provider, everyone else to the international one. */
public class RoutingSmsSender implements SmsSender {

    private final SmsSender india;
    private final SmsSender international;

    public RoutingSmsSender(SmsSender india, SmsSender international) {
        this.india = india;
        this.international = international;
    }

    @Override
    public void sendCode(String phone, String code, int validMinutes) {
        (phone.startsWith("+91") ? india : international).sendCode(phone, code, validMinutes);
    }

    @Override
    public boolean isReal() {
        return india.isReal() && international.isReal();
    }
}
