package selftest;

/** Fake 1.18.2 MultiPlayerGameMode: 3-arg useItem, 4-arg useItemOn. */
public class FakeGameModeOld {
    public int useItemCalls;
    public Object lastHit;

    public Object getPlayerMode() { return new FakeGameType(); }

    public Object useItem(Object player, Object level, Object hand) {
        useItemCalls++;
        return FakeInteractionResult.SUCCESS;
    }

    public Object useItemOn(Object player, Object level, Object hand, Object hit) {
        lastHit = hit;
        return FakeInteractionResult.SUCCESS;
    }
}
