// Aquanode Music - what some Aquanode Modular modules call on, standing in for the parts of the
// synthesizer the app does not include.
#include <cstdint>
#include <string>
#include <vector>

// Filter Table EQ's Load menu reads the synthesizer's built-in wavetables (Vita's, Aquatique's, the
// Wavetable module's); the app has none of them, so its own seven tables are what it offers
int aqBuiltinTableCount (int) { return 0; }
std::string aqBuiltinTableName (int, int) { return {}; }
std::vector<float> aqBuiltinTable (int, int, uint32_t, std::string& name) { name.clear(); return {}; }
