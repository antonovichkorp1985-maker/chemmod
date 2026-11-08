package proto

import (
	"fmt"
	"math"
	"strings"

	"chemmod/sidcar/proto"
)

type sidcarServer struct {
	pb.UnimplementedSidcarServer
}

func (s *sidcarServer) ComputeChemistry(ctx context.Context, req *pb.ChemRequest) (*pb.ChemResponse, error) {
	smiles := strings.TrimSpace(req.Smiles)
	temp := req.Temperature
	pressure := float64(req.PressurePa)

	var formula string
	var molarMass float64
	var boilingPoint float64
	var state string
	var density float64

	switch {
	case smiles == "CCO" || strings.EqualFold(smiles, "ethanol"):
		formula = "C2H6O"
		molarMass = 46.07
		boilingPoint = 78.37
		state = "liquid"
		density = 789.0
	case strings.EqualFold(smiles, "CC(=O)O") || strings.EqualFold(smiles, "acetic acid"):
		formula = "C2H4O2"
		molarMass = 60.05
		boilingPoint = 118.1
		state = "liquid"
		density = 1049.0
	case strings.EqualFold(smiles, "O") || strings.EqualFold(smiles, "water"):
		formula = "H2O"
		molarMass = 18.015
		boilingPoint = 100.0
		state = "liquid"
		density = 1000.0
	default:
		formula = "unknown"
		molarMass = 0.0
		boilingPoint = 0.0
		state = "unknown"
		density = 0.0
	}

	if temp > 0 {
		boilingPoint = temp
	}

	return &pb.ChemResponse{
		Formula:        formula,
		MolarMass:      molarMass,
		BoilingPointC:  boilingPoint,
		State:          state,
		DensityKgM3:    density,
	}, nil
}