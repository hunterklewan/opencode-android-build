// The attempt budget applies to transport failures only. Quota is authoritative.
#[derive(Debug, PartialEq)]
pub(crate) enum Step { Done, Stop, Retry(u64), Rest }

pub(crate) fn step(state: &str, attempt: i64, budget: i64) -> Step {
    match state {
        "ok" => Step::Done,
        "stopped" => Step::Stop,
        "limit" => Step::Rest,
        _ if attempt >= budget => Step::Rest,
        _ => Step::Retry(match attempt { 1 => 2, 2 => 4, _ => 8 }),
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn transport_uses_full_budget_then_restarts() {
        for n in [15, 20, 50] {
            for _ in 0..4 {
                for i in 1..n { assert!(matches!(step("failed",i,n),Step::Retry(_))); }
                assert_eq!(step("failed",n,n),Step::Rest);
            }
        }
    }
    #[test]
    fn terminal_states_win_even_at_boundary() {
        for n in [1,2,20] {
            assert_eq!(step("ok",n,20),Step::Done);
            assert_eq!(step("limit",n,20),Step::Rest);
            assert_eq!(step("stopped",n,20),Step::Stop);
        }
        assert_eq!(step("failed",2,20),Step::Retry(4));
    }
}
