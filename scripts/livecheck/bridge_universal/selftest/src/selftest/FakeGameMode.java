package selftest;

/** Fake modern (1.20.1/1.21.1/26.x) MultiPlayerGameMode: 2-arg useItem, 3-arg useItemOn. */
public class FakeGameMode {
    public int useItemCalls;
    public Object lastUseItemHand;
    public Object lastHit;
    public Object lastUseItemOnHand;

    public Object getPlayerMode() { return new FakeGameType(); }

    public Object useItem(Object player, Object hand) {
        useItemCalls++;
        lastUseItemHand = hand;
        return FakeInteractionResult.SUCCESS;
    }

    public Object useItemOn(Object player, Object hand, Object hit) {
        lastUseItemOnHand = hand;
        lastHit = hit;
        return FakeInteractionResult.SUCCESS;
    }
}
