//! Loads a .rnote file and saves it again, for checking the result with rnote-cli.

fn main() -> anyhow::Result<()> {
    let mut args = std::env::args().skip(1);
    let (Some(input), Some(output)) = (args.next(), args.next()) else {
        anyhow::bail!("usage: resave <input.rnote> <output.rnote>");
    };
    let snapshot = ink_engine::EngineSnapshot::load_from_rnote_bytes(&std::fs::read(input)?)?;
    std::fs::write(output, snapshot.save_as_rnote_bytes()?)?;
    Ok(())
}
